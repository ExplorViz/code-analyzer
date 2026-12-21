package net.explorviz.code.analysis.service;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParseResult;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ParserConfiguration.LanguageLevel;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.Node;
import com.github.javaparser.ast.body.CallableDeclaration;
import com.github.javaparser.ast.body.ClassOrInterfaceDeclaration;
import com.github.javaparser.ast.body.CompactConstructorDeclaration;
import com.github.javaparser.ast.body.FieldDeclaration;
import com.github.javaparser.ast.body.Parameter;
import com.github.javaparser.ast.body.TypeDeclaration;
import com.github.javaparser.ast.body.VariableDeclarator;
import com.github.javaparser.ast.expr.Expression;
import com.github.javaparser.ast.expr.FieldAccessExpr;
import com.github.javaparser.ast.expr.MethodCallExpr;
import com.github.javaparser.ast.expr.MethodReferenceExpr;
import com.github.javaparser.ast.expr.ObjectCreationExpr;
import com.github.javaparser.ast.stmt.ExplicitConstructorInvocationStmt;
import com.github.javaparser.ast.type.Type;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.explorviz.code.analysis.handler.ClassDataHandler;
import net.explorviz.code.analysis.handler.JavaFileDataHandler;
import net.explorviz.code.analysis.handler.MethodDataHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Detects the methods that the methods of a Java file call, using JavaParser.
 *
 * <p>The structure of Java files (classes, methods, fields, imports, inheritance) is determined by
 * the ANTLR parser. ANTLR does not record which methods a method calls, so this analyzer parses the
 * file a second time and adds the called methods as outgoing method calls to the methods ANTLR
 * found. Without symbol resolution, the class of a call target is known when the receiver is
 *
 * <ul>
 *   <li>a newly created object: {@code new Foo()} calls the constructor of {@code Foo},
 *   <li>a class: {@code Foo.bar()} and {@code Foo::bar},
 *   <li>a field, parameter or local variable with a declared type: {@code foo.bar()},
 *   <li>the class itself: {@code bar()} and {@code this.bar()}, or an enclosing class that declares
 *       the method, or else the superclass,
 *   <li>the superclass: {@code super.bar()} and {@code super(..)}.
 * </ul>
 *
 * <p>Targets have the form {@code Class#method/argumentCount}, e.g. {@code OrderRepository#save/1},
 * with the simple name of the class. Constructors are named like their class: {@code
 * Order#Order/2}. Method references do not tell the number of arguments, so they have none: {@code
 * Notifier#notify}.
 */
public final class JavaDependencyAnalyzer {

  private static final Logger LOGGER = LoggerFactory.getLogger(JavaDependencyAnalyzer.class);

  /** JavaParser instances are not thread-safe, and files are analyzed in parallel. */
  private static final ThreadLocal<JavaParser> PARSER =
      ThreadLocal.withInitial(
          () ->
              new JavaParser(
                  new ParserConfiguration()
                      .setLanguageLevel(LanguageLevel.JAVA_25)
                      .setAttributeComments(false)));

  private JavaDependencyAnalyzer() {}

  /** Separates the class of a call target from its method. */
  public static final String METHOD_SEPARATOR = "#";

  /** Separates a call target from the number of arguments it is called with. */
  public static final String ARGUMENT_COUNT_SEPARATOR = "/";

  /**
   * Adds the methods called by the methods of the file to the methods of the given handler.
   *
   * @param fileDataHandler the handler the ANTLR parser filled for the file
   * @param fileContent the content of the file
   */
  public static void analyze(final JavaFileDataHandler fileDataHandler, final String fileContent) {
    try {
      final ParseResult<CompilationUnit> result = PARSER.get().parse(fileContent);
      if (result.getResult().isEmpty()) {
        LOGGER.debug(
            "JavaParser could not parse {}: {}",
            fileDataHandler.getFileName(),
            result.getProblems());
        return;
      }
      final CompilationUnit cu = result.getResult().get();
      final boolean hasPackage = cu.getPackageDeclaration().isPresent();
      for (final TypeDeclaration<?> type : cu.findAll(TypeDeclaration.class)) {
        final ClassDataHandler classData = fileDataHandler.getClassData(classKey(type, hasPackage));
        if (classData != null) {
          analyzeType(type, classData);
        }
      }
    } catch (RuntimeException | StackOverflowError e) {
      // The dependencies are an addition to the file data, which must not get lost because of them.
      LOGGER.debug("Dependency analysis failed for {}", fileDataHandler.getFileName(), e);
    }
  }

  /** The key under which the ANTLR parser registered the class, see JavaFileDataListener. */
  private static String classKey(final TypeDeclaration<?> type, final boolean hasPackage) {
    if (!hasPackage) {
      return type.getNameAsString();
    }
    return type.getFullyQualifiedName().orElse(type.getNameAsString());
  }

  private static void analyzeType(final TypeDeclaration<?> type, final ClassDataHandler classData) {
    final Map<String, String> fieldTypes = new HashMap<>();
    collectFieldTypes(type, fieldTypes);
    final String superclass = superclassOf(type);

    for (final Node member : type.getMembers()) {
      if (member instanceof CallableDeclaration<?> callable) {
        addCalls(
            callable, callable.getNameAsString(), type, classData, fieldTypes, superclass, true);
      } else if (member instanceof CompactConstructorDeclaration constructor) {
        addCalls(
            constructor,
            constructor.getNameAsString(),
            type,
            classData,
            fieldTypes,
            superclass,
            false);
      }
    }
  }

  private static void addCalls(
      final Node callable,
      final String name,
      final TypeDeclaration<?> type,
      final ClassDataHandler classData,
      final Map<String, String> fieldTypes,
      final String superclass,
      final boolean hasParameters) {
    final int line =
        callable instanceof CallableDeclaration<?> declaration
            ? declaration.getName().getBegin().map(position -> position.line).orElse(-1)
            : callable.getBegin().map(position -> position.line).orElse(-1);
    final MethodDataHandler method = classData.findMethod(name, line);
    if (method == null) {
      return;
    }

    final Map<String, String> variableTypes = new HashMap<>(fieldTypes);
    if (hasParameters && callable instanceof CallableDeclaration<?> declaration) {
      for (final Parameter parameter : declaration.getParameters()) {
        simpleTypeName(parameter.getType())
            .ifPresent(t -> variableTypes.put(parameter.getNameAsString(), t));
      }
    }
    for (final VariableDeclarator variable : callable.findAll(VariableDeclarator.class)) {
      declaredType(variable).ifPresent(t -> variableTypes.put(variable.getNameAsString(), t));
    }
    for (final Parameter parameter : callable.findAll(Parameter.class)) {
      simpleTypeName(parameter.getType())
          .ifPresent(t -> variableTypes.putIfAbsent(parameter.getNameAsString(), t));
    }

    final Set<String> targets = new LinkedHashSet<>();
    for (final ObjectCreationExpr creation : callable.findAll(ObjectCreationExpr.class)) {
      final String created = creation.getType().getNameAsString();
      targets.add(target(created, created, creation.getArguments().size()));
    }
    for (final ExplicitConstructorInvocationStmt invocation :
        callable.findAll(ExplicitConstructorInvocationStmt.class)) {
      final String called = invocation.isThis() ? type.getNameAsString() : superclass;
      if (called != null) {
        targets.add(target(called, called, invocation.getArguments().size()));
      }
    }
    for (final MethodCallExpr call : callable.findAll(MethodCallExpr.class)) {
      final String methodName = call.getNameAsString();
      final Optional<String> receiver =
          call.getScope().isPresent() && !call.getScope().get().isThisExpr()
              ? receiverType(call.getScope().get(), variableTypes, superclass)
              : declaringClass(call, methodName, superclass);
      receiver.ifPresent(r -> targets.add(target(r, methodName, call.getArguments().size())));
    }
    for (final MethodReferenceExpr reference : callable.findAll(MethodReferenceExpr.class)) {
      final Expression scope = reference.getScope();
      final Optional<String> receiver =
          scope.isTypeExpr()
              ? simpleTypeName(scope.asTypeExpr().getType())
              : receiverType(scope, variableTypes, superclass);
      receiver.ifPresent(
          r ->
              targets.add(
                  r
                      + METHOD_SEPARATOR
                      + ("new".equals(reference.getIdentifier()) ? r : reference.getIdentifier())));
    }

    targets.forEach(method::addOutgoingMethodCallIfAbsent);
  }

  private static String target(
      final String className, final String methodName, final int argumentCount) {
    return className + METHOD_SEPARATOR + methodName + ARGUMENT_COUNT_SEPARATOR + argumentCount;
  }

  /**
   * The class of a method called without receiver or on {@code this}: the innermost enclosing class
   * that declares a method of that name, or else the superclass of the class of the call.
   */
  private static Optional<String> declaringClass(
      final MethodCallExpr call, final String methodName, final String superclass) {
    Optional<Node> node = call.getParentNode();
    while (node.isPresent()) {
      if (node.get() instanceof TypeDeclaration<?> enclosing
          && !enclosing.getMethodsByName(methodName).isEmpty()) {
        return Optional.of(enclosing.getNameAsString());
      }
      node = node.get().getParentNode();
    }
    return Optional.ofNullable(superclass);
  }

  private static Optional<String> receiverType(
      final Expression scope, final Map<String, String> variableTypes, final String superclass) {
    if (scope.isNameExpr()) {
      final String name = scope.asNameExpr().getNameAsString();
      final String variableType = variableTypes.get(name);
      if (variableType != null) {
        return Optional.of(variableType);
      }
      return looksLikeClassName(name) ? Optional.of(name) : Optional.empty();
    }
    if (scope.isFieldAccessExpr()) {
      final FieldAccessExpr access = scope.asFieldAccessExpr();
      if (access.getScope().isThisExpr()) {
        return Optional.ofNullable(variableTypes.get(access.getNameAsString()));
      }
      // A qualified class name, e.g. java.util.Objects.equals(..)
      final String name = access.getNameAsString();
      return looksLikeClassName(name) && isPackageName(access.getScope())
          ? Optional.of(name)
          : Optional.empty();
    }
    if (scope.isSuperExpr()) {
      return Optional.ofNullable(superclass);
    }
    return Optional.empty();
  }

  /** Class names start with an upper case letter; constants (e.g. LOGGER) are all upper case. */
  private static boolean looksLikeClassName(final String name) {
    return !name.isEmpty()
        && Character.isUpperCase(name.charAt(0))
        && !name.equals(name.toUpperCase(java.util.Locale.ROOT));
  }

  private static boolean isPackageName(final Expression expression) {
    if (expression.isNameExpr()) {
      return Character.isLowerCase(expression.asNameExpr().getNameAsString().charAt(0));
    }
    if (expression.isFieldAccessExpr()) {
      final FieldAccessExpr access = expression.asFieldAccessExpr();
      return Character.isLowerCase(access.getNameAsString().charAt(0))
          && isPackageName(access.getScope());
    }
    return false;
  }

  /** Fields of the type and of the types it is nested in, the innermost declaration first. */
  private static void collectFieldTypes(final Node type, final Map<String, String> fieldTypes) {
    if (type instanceof TypeDeclaration<?> declaration) {
      for (final FieldDeclaration field : declaration.getFields()) {
        for (final VariableDeclarator variable : field.getVariables()) {
          declaredType(variable)
              .ifPresent(t -> fieldTypes.putIfAbsent(variable.getNameAsString(), t));
        }
      }
    }
    type.getParentNode().ifPresent(parent -> collectFieldTypes(parent, fieldTypes));
  }

  private static Optional<String> declaredType(final VariableDeclarator variable) {
    if (variable.getType().isVarType()) {
      return variable
          .getInitializer()
          .filter(Expression::isObjectCreationExpr)
          .map(init -> init.asObjectCreationExpr().getType().getNameAsString());
    }
    return simpleTypeName(variable.getType());
  }

  private static Optional<String> simpleTypeName(final Type type) {
    Type elementType = type;
    while (elementType.isArrayType()) {
      elementType = elementType.asArrayType().getComponentType();
    }
    return elementType.isClassOrInterfaceType()
        ? Optional.of(elementType.asClassOrInterfaceType().getNameAsString())
        : Optional.empty();
  }

  private static String superclassOf(final TypeDeclaration<?> type) {
    if (type instanceof ClassOrInterfaceDeclaration declaration
        && !declaration.isInterface()
        && declaration.getExtendedTypes().isNonEmpty()) {
      return declaration.getExtendedTypes(0).getNameAsString();
    }
    return null;
  }
}
