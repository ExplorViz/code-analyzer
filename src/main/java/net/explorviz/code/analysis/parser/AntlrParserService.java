package net.explorviz.code.analysis.parser;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.IOException;
import java.nio.file.Path;
import net.explorviz.code.analysis.antlr.generated.java.JavaLexer;
import net.explorviz.code.analysis.antlr.generated.java.JavaParser;
import net.explorviz.code.analysis.handler.JavaFileDataHandler;
import net.explorviz.code.analysis.listener.JavaFileDataListener;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.ParseTreeWalker;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** ANTLR-based parser service for analyzing Java source code. */
@ApplicationScoped
public class AntlrParserService {

  public static final Logger LOGGER = LoggerFactory.getLogger(AntlrParserService.class);

  @Inject AntlrParseSettings parseSettings = new AntlrParseSettings();

  @ConfigProperty(name = "explorviz.gitanalysis.assume-unresolved-types-from-wildcard-imports")
  /* default */ boolean wildcardImportProperty;

  public JavaFileDataHandler parseFileContent(
      final String fileContent, final String fileName, final String fileHash) {
    try {
      LOGGER.trace("Parsing file content for {}", fileName);
      final CharStream charStream = CharStreams.fromString(fileContent);
      return parse(charStream, fileName, fileHash);
    } catch (Exception e) {
      AntlrParserUtils.logParseFailure(LOGGER, "Failed to parse file content", fileName, e);
      return null;
    }
  }

  public JavaFileDataHandler parseFile(final String pathToFile, final String fileHash)
      throws IOException {
    try {
      final Path path = Path.of(pathToFile);
      LOGGER.trace("Parsing file for {}", pathToFile);
      final CharStream charStream = CharStreams.fromPath(path);
      return parse(charStream, path.getFileName().toString(), fileHash);
    } catch (IOException e) {
      LOGGER.error("Failed to read file {}: {}", pathToFile, e.getMessage());
      throw e;
    } catch (Exception e) {
      AntlrParserUtils.logParseFailure(LOGGER, "Failed to parse file", pathToFile, e);
      return null;
    }
  }

  private JavaFileDataHandler parse(
      final CharStream charStream, final String fileName, final String fileHash) {
    final JavaLexer lexer = new JavaLexer(charStream);
    AntlrParserUtils.configureLexer(lexer);
    final CommonTokenStream tokens = new CommonTokenStream(lexer);
    final JavaParser parser = new JavaParser(tokens);

    final ParseTree compilationUnit =
        AntlrParserUtils.parseTwoStage(
            parser,
            tokens,
            LOGGER,
            fileName,
            parseSettings.parseTimeoutMs(),
            parser::compilationUnit);

    final JavaFileDataHandler fileDataHandler = new JavaFileDataHandler(fileName);
    fileDataHandler.setFileHash(fileHash);

    final JavaFileDataListener listener =
        new JavaFileDataListener(fileDataHandler, wildcardImportProperty, tokens);
    final ParseTreeWalker walker = new ParseTreeWalker();
    walker.walk(listener, compilationUnit);

    return fileDataHandler;
  }

  public void reset() {
    LOGGER.trace("Reset called..");
  }
}
