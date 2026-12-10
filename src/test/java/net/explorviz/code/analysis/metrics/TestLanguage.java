package net.explorviz.code.analysis.metrics;

import net.explorviz.code.analysis.handler.AbstractFileDataHandler;
import net.explorviz.code.analysis.parser.UntimedParserServices;
import net.explorviz.code.proto.FileData;
import org.junit.jupiter.api.Assertions;

/** Languages whose source snippets can be analyzed. */
enum TestLanguage {
  JAVA("java", "java"),
  C("c", "c"),
  CPP("cpp", "cpp"),
  CSHARP("csharp", "cs"),
  GO("go", "go"),
  JAVASCRIPT("javascript", "js"),
  KOTLIN("kotlin", "kt"),
  PHP("php", "php"),
  PYTHON("python", "py"),
  RUST("rust", "rs"),
  SWIFT("swift", "swift"),
  TYPESCRIPT("javascript", "ts");

  private final String directory;
  private final String extension;

  TestLanguage(final String directory, final String extension) {
    this.directory = directory;
    this.extension = extension;
  }

  /** Directory of the resources of the language. */
  String directory() {
    return directory;
  }

  String extension() {
    return extension;
  }

  FileData parse(final String source) {
    final AbstractFileDataHandler handler = tryParse(source);
    Assertions.assertNotNull(handler, source);
    return handler.getProtoBufObject();
  }

  /** Returns {@code null} if the analysis fails. */
  AbstractFileDataHandler tryParse(final String source) {
    final String file = "Test." + extension;
    final String hash = "hash";
    return switch (this) {
      case JAVA -> UntimedParserServices.java().parseFileContent(source, file, hash);
      case C -> UntimedParserServices.c().parseFileContent(source, file, hash);
      case CPP -> UntimedParserServices.cpp().parseFileContent(source, file, hash);
      case CSHARP -> UntimedParserServices.csharp().parseFileContent(source, file, hash);
      case GO -> UntimedParserServices.go().parseFileContent(source, file, hash);
      case JAVASCRIPT, TYPESCRIPT ->
          UntimedParserServices.typeScript().parseFileContent(source, file, hash);
      case KOTLIN -> UntimedParserServices.kotlin().parseFileContent(source, file, hash);
      case PHP -> UntimedParserServices.php().parseFileContent(source, file, hash);
      case PYTHON -> UntimedParserServices.python().parseFileContent(source, file, hash);
      case RUST -> UntimedParserServices.rust().parseFileContent(source, file, hash);
      case SWIFT -> UntimedParserServices.swift().parseFileContent(source, file, hash);
    };
  }
}
