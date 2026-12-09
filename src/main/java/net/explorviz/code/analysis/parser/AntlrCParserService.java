package net.explorviz.code.analysis.parser;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.IOException;
import java.nio.file.Path;
import net.explorviz.code.analysis.antlr.generated.c.CLexer;
import net.explorviz.code.analysis.antlr.generated.c.CParser;
import net.explorviz.code.analysis.handler.CFileDataHandler;
import net.explorviz.code.analysis.listener.CFileDataListener;
import org.antlr.v4.runtime.CharStream;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.ParseTreeWalker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** ANTLR-based parser service for analyzing C source code. */
@ApplicationScoped
public class AntlrCParserService {

  public static final Logger LOGGER = LoggerFactory.getLogger(AntlrCParserService.class);

  @Inject AntlrParseSettings parseSettings = new AntlrParseSettings();

  public CFileDataHandler parseFileContent(
      final String fileContent, final String fileName, final String fileHash) {
    try {
      LOGGER.trace("Parsing C file content for {}", fileName);
      final CharStream charStream = CharStreams.fromString(fileContent, fileName);
      return parse(charStream, fileName, fileHash);
    } catch (Exception e) {
      AntlrParserUtils.logParseFailure(LOGGER, "Failed to parse C file content", fileName, e);
      return null;
    }
  }

  public CFileDataHandler parseFile(final String pathToFile, final String fileHash)
      throws IOException {
    try {
      final Path path = Path.of(pathToFile);
      LOGGER.trace("Parsing C file for {}", pathToFile);
      final CharStream charStream = CharStreams.fromPath(path);
      return parse(charStream, path.getFileName().toString(), fileHash);
    } catch (IOException e) {
      LOGGER.error("Failed to read C file {}: {}", pathToFile, e.getMessage());
      throw e;
    } catch (Exception e) {
      AntlrParserUtils.logParseFailure(LOGGER, "Failed to parse C file", pathToFile, e);
      return null;
    }
  }

  private CFileDataHandler parse(
      final CharStream charStream, final String fileName, final String fileHash) {
    final CLexer lexer = new CLexer(charStream);
    AntlrParserUtils.configureLexer(lexer);
    final CommonTokenStream tokens = new CommonTokenStream(lexer);
    tokens.fill();
    final CParser parser = new CParser(tokens);

    final CFileDataHandler fileDataHandler = new CFileDataHandler(fileName);
    fileDataHandler.setFileHash(fileHash);
    final CFileDataListener listener = new CFileDataListener(fileDataHandler, tokens);

    listener.populateLexerMetrics();

    ParseTree compilationUnit = null;
    try {
      compilationUnit =
          AntlrParserUtils.parseTwoStage(
              parser,
              tokens,
              LOGGER,
              fileName,
              parseSettings.parseTimeoutMs(),
              parser::compilationUnit);
    } catch (Exception e) {
      AntlrParserUtils.logParseFailure(LOGGER, "Could not build parse tree", fileName, e);
    }

    if (compilationUnit != null) {
      try {
        final ParseTreeWalker walker = new ParseTreeWalker();
        walker.walk(listener, compilationUnit);
      } catch (RuntimeException e) {
        AntlrParserUtils.logParseFailure(LOGGER, "Parse tree walk failed", fileName, e);
      }
    }

    return fileDataHandler;
  }

  public void reset() {
    LOGGER.trace("Reset called..");
  }
}
