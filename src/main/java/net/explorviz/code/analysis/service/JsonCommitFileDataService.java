package net.explorviz.code.analysis.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import net.explorviz.code.proto.ClassData;
import net.explorviz.code.proto.ClassType;
import net.explorviz.code.proto.FieldData;
import net.explorviz.code.proto.FileData;
import net.explorviz.code.proto.FunctionData;
import net.explorviz.code.proto.Language;
import net.explorviz.code.proto.ParameterData;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

@ApplicationScoped
public class JsonCommitFileDataService {

  @Inject ObjectMapper objectMapper;

  private record FileRef(String filePath, String fileHash) {}

  public List<FileData> loadFileDataForCommit(
      Path appDir,
      JsonNode commitReportJson,
      String fallbackLandscapeToken,
      String fallbackRepoName
  ) throws IOException {
    Objects.requireNonNull(appDir, "appDir must not be null");
    Objects.requireNonNull(commitReportJson, "commitReportJson must not be null");

    Path normalizedAppDir = appDir.toAbsolutePath().normalize();
    if (!Files.isDirectory(normalizedAppDir)) {
      throw new IllegalArgumentException("App directory does not exists: " + normalizedAppDir);
    }

    List<FileRef> commitFiles = extractCommitFiles(commitReportJson);
    List<FileData> result = new ArrayList<>(commitFiles.size());

    for (FileRef ref : commitFiles) {
      Optional<Path> jsonFile = resolveFileJson(normalizedAppDir, ref);
      if (jsonFile.isEmpty()) {
        continue;
      }
      JsonNode fileNode = objectMapper.readTree(jsonFile.get().toFile());
      result.add(toFileData(fileNode, ref, fallbackLandscapeToken, fallbackRepoName));
    }

    return result;
  }

  private static List<FileRef> extractCommitFiles(JsonNode report) {
    Map<String, FileRef> unique = new LinkedHashMap<>();

    for (String listField : List.of("addedFiles", "modifiedFiles", "unchangedFiles")) {
      JsonNode array = report.path(listField);
      if (!array.isArray()) {
        continue;
      }
      for (JsonNode entry : array) {
        addFileRef(unique, entry);
      }
    }

      JsonNode renamedArray = report.path("renamedFiles");
      if (renamedArray.isArray()) {
        for (JsonNode renameEntry : renamedArray) {
          JsonNode newFile = renameEntry.path("newFile");
          if (newFile.isObject()) {
            addFileRef(unique, newFile);
          }
        }
      }

      return List.copyOf(unique.values());
  }

  private static void addFileRef(Map<String, FileRef> unique, JsonNode node) {
    if (!node.isObject()) {
      return;
    }
    String filePath = textOrEmpty(node, "filePath");
    String fileHash = textOrEmpty(node, "fileHash");
    if (filePath.isBlank() && fileHash.isBlank()) {
      return;
    }
    String key = filePath + "|" + fileHash;
    unique.putIfAbsent(key, new FileRef(filePath, fileHash));
  }

  private static Optional<Path> resolveFileJson(Path filesRoot, FileRef ref) throws IOException {
    if (!ref.filePath().isBlank() && !ref.fileHash().isBlank()) {
      Path direct = filesRoot.resolve(ref.filePath() + "_" + ref.fileHash() + ".json").normalize();
      if (direct.startsWith(filesRoot) && Files.isRegularFile(direct)) {
        return Optional.of(direct);
      }
    }

    if (ref.fileHash().isBlank()) {
      return Optional.empty();
    }

    String hashSuffix = "_" + ref.fileHash() + ".json";
    try (Stream<Path> walk = Files.walk(filesRoot)) {
      return walk
          .filter(Files::isRegularFile)
          .filter(p -> p.getFileName().toString().endsWith(hashSuffix))
          .findFirst();
    }
  }

  private static FileData toFileData(
      JsonNode json,
      FileRef ref,
      String fallbackLandscapeToken,
      String fallbackRepoName
  ) {
    String landscapeToken = firstNonBlank(textOrNull(json, "landscapeToken"), fallbackLandscapeToken);
    String repoName = firstNonBlank(textOrNull(json, "repositoryName"), fallbackRepoName);
    String fileHash = firstNonBlank(textOrNull(json, "fileHash"), ref.fileHash());
    String filePath = firstNonBlank(textOrNull(json, "filePath"), ref.filePath());

    FileData.Builder builder = FileData.newBuilder()
        .setLandscapeToken(landscapeToken)
        .setRepositoryName(repoName)
        .setFileHash(fileHash)
        .setFilePath(filePath)
        .setLanguage(toLanguage(json.path("language")))
        .addAllImportNames(readStringList(json, "importNames"))
        .addAllClasses(readClassList(json, "classes"))
        .addAllFunctions(readFunctionList(json, "functions"))
        .putAllMetrics(readDoubleMap(json, "metrics"))
        .setLastEditor(firstNonBlank(textOrNull(json, "lastEditor"), ""))
        .setAddedLines(intOrZero(json, "addedLines"))
        .setModifiedLines(intOrZero(json, "modifiedLines"))
        .setDeletedLines(intOrZero(json, "deletedLines"));

    String packageName = textOrNull(json, "packageName");
    if (packageName != null) {
      builder.setPackageName(packageName);
    }

    return builder.build();
  }

  private static ClassData toClassData(JsonNode node) {
    return ClassData.newBuilder()
        .setName(textOrEmpty(node, "name"))
        .setType(toClassType(node.path("type")))
        .addAllModifiers(readStringList(node, "modifiers"))
        .addAllImplementedInterfaces(readStringList(node, "implementedInterfaces"))
        .addAllSuperclasses(readStringList(node, "superclasses"))
        .addAllAnnotations(readStringList(node, "annotations"))
        .addAllFields(readFieldList(node, "fields"))
        .addAllInnerClasses(readClassList(node, "innerClasses"))
        .addAllFunctions(readFunctionList(node, "functions"))
        .addAllEnumValues(readStringList(node, "enumValues"))
        .putAllMetrics(readDoubleMap(node, "metrics"))
        .build();
  }

  private static FunctionData toFunctionData(JsonNode node) {
    return FunctionData.newBuilder()
        .setName(textOrEmpty(node, "name"))
        .setReturnType(firstNonBlank(textOrNull(node, "returnType"), ""))
        .setIsConstructor(boolOrFalse(node, "isConstructor"))
        .addAllAnnotations(readStringList(node, "annotations"))
        .addAllModifiers(readStringList(node, "modifiers"))
        .addAllParameters(readParameterList(node, "parameters"))
        .addAllOutgoingMethodCalls(readStringList(node, "outgoingMethodCalls"))
        .putAllMetrics(readDoubleMap(node, "metrics"))
        .setStartLine(intOrZero(node, "startLine"))
        .setEndLine(intOrZero(node, "endLine"))
        .build();
  }

  private static ParameterData toParameterData(JsonNode node) {
    return ParameterData.newBuilder()
        .setName(textOrEmpty(node, "name"))
        .setType(textOrEmpty(node, "type"))
        .addAllModifiers(readStringList(node, "modifiers"))
        .build();
  }

  private static FieldData toFieldData(JsonNode node) {
    return FieldData.newBuilder()
        .setName(textOrEmpty(node, "name"))
        .setType(textOrEmpty(node, "type"))
        .addAllModifiers(readStringList(node, "modifiers"))
        .build();
  }

  private static Language toLanguage(JsonNode node) {
    if (node == null || node.isMissingNode() || node.isNull()) {
      return Language.LANGUAGE_UNSPECIFIED;
    }
    if (node.isIntegralNumber()) {
      Language byNumber = Language.forNumber(node.asInt());
      return byNumber != null ? byNumber : Language.LANGUAGE_UNSPECIFIED;
    }
    if (node.isTextual()) {
      String normalized = node.asText().trim().toUpperCase(Locale.ROOT);
      if ("C#".equals(normalized) || "C_SHARP".equals(normalized)) {
        return Language.CSHARP;
      }
      if ("C++".equals(normalized)) {
        return Language.CPP;
      }
      if ("JS".equals(normalized)) {
        return Language.JAVASCRIPT;
      }
      if ("TS".equals(normalized)) {
        return Language.TYPESCRIPT;
      }
      try {
        return Language.valueOf(normalized);
      } catch (IllegalArgumentException ignored) {
        return Language.LANGUAGE_UNSPECIFIED;
      }
    }
    return Language.LANGUAGE_UNSPECIFIED;
  }

  private static ClassType toClassType(JsonNode node) {
    if (node == null || node.isMissingNode() || node.isNull()) {
      return ClassType.CLASS_TYPE_UNSPECIFIED;
    }
    if (node.isIntegralNumber()) {
      ClassType byNumber = ClassType.forNumber(node.asInt());
      return byNumber != null ? byNumber : ClassType.CLASS_TYPE_UNSPECIFIED;
    }
    if (node.isTextual()) {
      String normalized = node.asText().trim().toUpperCase(Locale.ROOT);
      try {
        return ClassType.valueOf(normalized);
      } catch (IllegalArgumentException ignored) {
        return ClassType.CLASS_TYPE_UNSPECIFIED;
      }
    }
    return ClassType.CLASS_TYPE_UNSPECIFIED;
  }

  private static List<ClassData> readClassList(JsonNode parent, String field) {
    JsonNode array = parent.path(field);
    if (!array.isArray()) {
      return List.of();
    }
    List<ClassData> list = new ArrayList<>(array.size());
    for (JsonNode item : array) {
      if (item.isObject()) {
        list.add(toClassData(item));
      }
    }
    return list;
  }

  private static List<FunctionData> readFunctionList(JsonNode parent, String field) {
    JsonNode array = parent.path(field);
    if (!array.isArray()) {
      return List.of();
    }
    List<FunctionData> list = new java.util.ArrayList<>(array.size());
    for (JsonNode item : array) {
      if (item.isObject()) {
        list.add(toFunctionData(item));
      }
    }
    return list;
  }

  private static List<ParameterData> readParameterList(JsonNode parent, String field) {
    JsonNode array = parent.path(field);
    if (!array.isArray()) {
      return List.of();
    }
    List<ParameterData> list = new java.util.ArrayList<>(array.size());
    for (JsonNode item : array) {
      if (item.isObject()) {
        list.add(toParameterData(item));
      }
    }
    return list;
  }

  private static List<FieldData> readFieldList(JsonNode parent, String field) {
    JsonNode array = parent.path(field);
    if (!array.isArray()) {
      return List.of();
    }
    List<FieldData> list = new java.util.ArrayList<>(array.size());
    for (JsonNode item : array) {
      if (item.isObject()) {
        list.add(toFieldData(item));
      }
    }
    return list;
  }

  private static List<String> readStringList(JsonNode parent, String field) {
    JsonNode array = parent.path(field);
    if (!array.isArray()) {
      return List.of();
    }
    List<String> list = new java.util.ArrayList<>(array.size());
    for (JsonNode item : array) {
      if (item.isTextual()) {
        list.add(item.asText());
      }
    }
    return list;
  }

  private static Map<String, Double> readDoubleMap(JsonNode parent, String field) {
    JsonNode obj = parent.path(field);
    if (!obj.isObject()) {
      return Map.of();
    }
    Map<String, Double> map = new java.util.LinkedHashMap<>();
    obj.fields().forEachRemaining(entry -> {
      if (entry.getValue().isNumber()) {
        map.put(entry.getKey(), entry.getValue().asDouble());
      }
    });
    return map;
  }

  private static String textOrEmpty(JsonNode node, String field) {
    String val = textOrNull(node, field);
    return val != null ? val : "";
  }

  private static String textOrNull(JsonNode node, String field) {
    JsonNode value = node.path(field);
    return value.isTextual() ? value.asText() : null;
  }

  private static int intOrZero(JsonNode node, String... fields) {
    for (String field : fields) {
      JsonNode value = node.path(field);
      if (value.canConvertToInt()) {
        return value.asInt();
      }
    }
    return 0;
  }

  private static boolean boolOrFalse(JsonNode node, String... fields) {
    for (String field : fields) {
      JsonNode value = node.path(field);
      if (value.isBoolean()) {
        return value.asBoolean();
      }
    }
    return false;
  }

  private static String firstNonBlank(String... values) {
    String found = firstNonBlankOrNull(values);
    return found != null ? found : "";
  }

  private static String firstNonBlankOrNull(String... values) {
    for (String v : values) {
      if (v != null && !v.isBlank()) {
        return v;
      }
    }
    return null;
  }
}
