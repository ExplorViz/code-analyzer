package net.explorviz.code.analysis.dependencies;

import java.util.List;
import net.explorviz.code.proto.AiCategory;
import net.explorviz.code.proto.DependencyData;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RequirementsFileParserTest {

  @ParameterizedTest
  @ValueSource(
      strings = {
        "requirements.txt",
        "Requirements.TXT",
        "backend/requirements.txt",
        "requirements-dev.txt",
        "requirements_test.txt",
        "dev-requirements.txt",
        "requirements.in",
        "requirements/base.txt",
        "service\\requirements\\prod.txt"
      })
  void recognizesRequirementsFiles(final String path) {
    Assertions.assertTrue(RequirementsFileParser.isRequirementsFile(path));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"notes.txt", "requirements.md", "requirements.py", "src/requirements", "base.txt"})
  void ignoresOtherFiles(final String path) {
    Assertions.assertFalse(RequirementsFileParser.isRequirementsFile(path));
  }

  @Test
  void parsesNamesVersionsExtrasAndMarkers() {
    final List<DependencyData> dependencies =
        RequirementsFileParser.parse(
            """
            numpy
            Django >= 4.2, < 5
            requests[security,socks]==2.31.0
            torch==2.1.0+cu118 ; platform_system == "Linux"
            simplejson (>=3.0)
            """);

    Assertions.assertEquals(5, dependencies.size());
    assertDependency(dependencies.get(0), "numpy", "", 1);
    assertDependency(dependencies.get(1), "django", ">=4.2,<5", 2);
    assertDependency(dependencies.get(2), "requests", "==2.31.0", 3);
    Assertions.assertEquals(List.of("security", "socks"), dependencies.get(2).getExtrasList());
    assertDependency(dependencies.get(3), "torch", "==2.1.0+cu118", 4);
    Assertions.assertEquals("platform_system == \"Linux\"", dependencies.get(3).getMarker());
    assertDependency(dependencies.get(4), "simplejson", ">=3.0", 5);
  }

  @Test
  void normalizesPackageNames() {
    final List<DependencyData> dependencies =
        RequirementsFileParser.parse("LangChain_OpenAI==0.2\nsentence.transformers\n");

    Assertions.assertEquals("langchain-openai", dependencies.get(0).getName());
    Assertions.assertEquals("sentence-transformers", dependencies.get(1).getName());
  }

  @Test
  void skipsCommentsBlankLinesAndOptions() {
    final List<DependencyData> dependencies =
        RequirementsFileParser.parse(
            """
            # Core dependencies
            -r base.txt
            -c constraints.txt
            --index-url https://pypi.example.org/simple
            -i https://pypi.example.org/simple
            --extra-index-url https://download.pytorch.org/whl/cu118

            openai>=1.0  # LLM client
            -e .
            """);

    Assertions.assertEquals(1, dependencies.size());
    assertDependency(dependencies.get(0), "openai", ">=1.0", 8);
  }

  @Test
  void joinsContinuationLinesAndDropsHashes() {
    final List<DependencyData> dependencies =
        RequirementsFileParser.parse(
            """
            anthropic==0.40.0 \\
                --hash=sha256:aaaa \\
                --hash=sha256:bbbb
                # via -r requirements.in
            httpx==0.27.0 \\
                --hash=sha256:cccc
            """);

    Assertions.assertEquals(2, dependencies.size());
    assertDependency(dependencies.get(0), "anthropic", "==0.40.0", 1);
    assertDependency(dependencies.get(1), "httpx", "==0.27.0", 5);
  }

  @Test
  void parsesDirectReferencesAndEditableInstalls() {
    final List<DependencyData> dependencies =
        RequirementsFileParser.parse(
            """
            langgraph[dev] @ git+https://example.org/langgraph.git ; python_version >= "3.10"
            -e git+https://github.com/run-llama/llama_index.git#egg=llama-index
            https://example.org/wheels/faiss_cpu-1.8.0-cp311-cp311-linux_x86_64.whl
            git+https://github.com/example/unnamed.git
            """);

    Assertions.assertEquals(3, dependencies.size());
    assertDependency(dependencies.get(0), "langgraph", "", 1);
    Assertions.assertEquals(List.of("dev"), dependencies.get(0).getExtrasList());
    Assertions.assertEquals("python_version >= \"3.10\"", dependencies.get(0).getMarker());
    assertDependency(dependencies.get(1), "llama-index", "", 2);
    assertDependency(dependencies.get(2), "faiss-cpu", "", 3);
  }

  @Test
  void skipsLinesThatAreNoRequirements() {
    final List<DependencyData> dependencies =
        RequirementsFileParser.parse(
            """
            The system shall answer support tickets.
            pandas==
            flask>=2.0 extra words
            """);

    Assertions.assertTrue(dependencies.isEmpty());
  }

  @Test
  void handlesWindowsLineEndingsAndByteOrderMark() {
    final List<DependencyData> dependencies =
        RequirementsFileParser.parse((char) 0xFEFF + "openai\r\nnumpy==1.26\r\n");

    Assertions.assertEquals(2, dependencies.size());
    assertDependency(dependencies.get(0), "openai", "", 1);
    assertDependency(dependencies.get(1), "numpy", "==1.26", 2);
  }

  @Test
  void handlesEmptyContent() {
    Assertions.assertTrue(RequirementsFileParser.parse("").isEmpty());
    Assertions.assertTrue(RequirementsFileParser.parse(null).isEmpty());
  }

  @Test
  void keepsRequirementWithDanglingContinuation() {
    final List<DependencyData> dependencies = RequirementsFileParser.parse("openai \\");

    Assertions.assertEquals(1, dependencies.size());
    assertDependency(dependencies.get(0), "openai", "", 1);
  }

  @Test
  void marksOnlyAiLibraries() {
    final List<DependencyData> dependencies =
        RequirementsFileParser.parse(
            """
            langchain-openai==0.2.0
            mcp[cli]
            chromadb
            flask
            """);

    Assertions.assertEquals("LangChain", dependencies.get(0).getAiLibrary().getName());
    Assertions.assertEquals(
        AiCategory.LLM_FRAMEWORK, dependencies.get(0).getAiLibrary().getCategory());
    Assertions.assertEquals(AiCategory.MCP, dependencies.get(1).getAiLibrary().getCategory());
    Assertions.assertEquals(
        AiCategory.VECTOR_STORE, dependencies.get(2).getAiLibrary().getCategory());
    Assertions.assertFalse(dependencies.get(3).hasAiLibrary());
  }

  private static void assertDependency(
      final DependencyData dependency,
      final String name,
      final String versionSpecifier,
      final int line) {
    Assertions.assertEquals(name, dependency.getName());
    Assertions.assertEquals(versionSpecifier, dependency.getVersionSpecifier());
    Assertions.assertEquals(line, dependency.getLine());
  }
}
