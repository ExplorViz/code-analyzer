package net.explorviz.code.analysis.parser;

/**
 * Parser services for tests that run without CDI. Like the {@code %test} profile, they have no
 * parse deadline: the default of a few seconds is too short for slow CI runners.
 */
public final class UntimedParserServices {

  private UntimedParserServices() {}

  public static AntlrParserService java() {
    final AntlrParserService service = new AntlrParserService();
    service.parseSettings = untimed();
    return service;
  }

  public static AntlrCParserService c() {
    final AntlrCParserService service = new AntlrCParserService();
    service.parseSettings = untimed();
    return service;
  }

  public static AntlrCppParserService cpp() {
    final AntlrCppParserService service = new AntlrCppParserService();
    service.parseSettings = untimed();
    return service;
  }

  public static AntlrCSharpParserService csharp() {
    final AntlrCSharpParserService service = new AntlrCSharpParserService();
    service.parseSettings = untimed();
    return service;
  }

  public static AntlrGoParserService go() {
    final AntlrGoParserService service = new AntlrGoParserService();
    service.parseSettings = untimed();
    return service;
  }

  public static AntlrTypeScriptParserService typeScript() {
    final AntlrTypeScriptParserService service = new AntlrTypeScriptParserService();
    service.parseSettings = untimed();
    return service;
  }

  public static AntlrKotlinParserService kotlin() {
    final AntlrKotlinParserService service = new AntlrKotlinParserService();
    service.parseSettings = untimed();
    return service;
  }

  public static AntlrPhpParserService php() {
    final AntlrPhpParserService service = new AntlrPhpParserService();
    service.parseSettings = untimed();
    return service;
  }

  public static AntlrPythonParserService python() {
    final AntlrPythonParserService service = new AntlrPythonParserService();
    service.parseSettings = untimed();
    return service;
  }

  public static AntlrRustParserService rust() {
    final AntlrRustParserService service = new AntlrRustParserService();
    service.parseSettings = untimed();
    return service;
  }

  public static AntlrSwiftParserService swift() {
    final AntlrSwiftParserService service = new AntlrSwiftParserService();
    service.parseSettings = untimed();
    return service;
  }

  private static AntlrParseSettings untimed() {
    final AntlrParseSettings settings = new AntlrParseSettings();
    settings.parseTimeoutMs = 0;
    return settings;
  }
}
