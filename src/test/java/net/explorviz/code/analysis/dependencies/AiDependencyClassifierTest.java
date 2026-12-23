package net.explorviz.code.analysis.dependencies;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;
import net.explorviz.code.proto.AiCategory;
import net.explorviz.code.proto.DependencyData;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AiDependencyClassifierTest {

  private static final String AI_TOPIC =
      "Topic :: Scientific/Engineering :: Artificial Intelligence";

  private final Map<String, String> responses = new ConcurrentHashMap<>();
  private final AtomicInteger requests = new AtomicInteger();
  private volatile boolean unavailable;
  private volatile boolean compressed;
  private HttpServer pypi;

  @BeforeEach
  void startServer() throws IOException {
    pypi = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    pypi.createContext(
        "/pypi/",
        exchange -> {
          requests.incrementAndGet();
          final String response = responses.get(exchange.getRequestURI().getPath().split("/")[2]);
          int status = response == null ? 404 : 200;
          if (unavailable) {
            status = 503;
          }
          final byte[] body = String.valueOf(response).getBytes(StandardCharsets.UTF_8);
          if (compressed) {
            exchange.getResponseHeaders().set("Content-Encoding", "gzip");
          }
          exchange.sendResponseHeaders(status, 0);
          try (OutputStream out =
              compressed
                  ? new GZIPOutputStream(exchange.getResponseBody())
                  : exchange.getResponseBody()) {
            out.write(body);
          }
          exchange.close();
        });
    pypi.start();
  }

  @AfterEach
  void stopServer() {
    pypi.stop(0);
  }

  @Test
  void addsCategoriesToKnownLibraries() {
    respond("fastmcp", AI_TOPIC, "\"agent, llm, mcp\"");

    final DependencyData dependency = refine(true, "fastmcp").get(0);

    Assertions.assertEquals("FastMCP", dependency.getLibrary().getName());
    Assertions.assertEquals(
        List.of(AiCategory.MCP, AiCategory.LLM_FRAMEWORK),
        dependency.getLibrary().getAiCategoriesList());
  }

  @Test
  void keepsCatalogCategoryWithoutUsefulMetadata() {
    respond("chromadb", "Topic :: Database", "null");

    Assertions.assertEquals(
        List.of(AiCategory.VECTOR_STORE),
        refine(true, "chromadb").get(0).getLibrary().getAiCategoriesList());
  }

  @Test
  void findsAiPackagesMissingInCatalog() {
    respond("new-ai-tool", AI_TOPIC, "null");
    respond("new-vector-db", "Topic :: Database", "\"vector database\"");

    final List<DependencyData> dependencies = refine(true, "new-ai-tool\nnew-vector-db\n");

    Assertions.assertEquals("new-ai-tool", dependencies.get(0).getLibrary().getName());
    Assertions.assertEquals(
        List.of(AiCategory.OTHER_AI), dependencies.get(0).getLibrary().getAiCategoriesList());
    Assertions.assertEquals(
        List.of(AiCategory.VECTOR_STORE), dependencies.get(1).getLibrary().getAiCategoriesList());
  }

  @Test
  void readsCompressedResponses() {
    compressed = true;
    respond("new-ai-tool", AI_TOPIC, "null");

    Assertions.assertTrue(refine(true, "new-ai-tool").get(0).hasLibrary());
  }

  @Test
  void leavesOtherPackagesUnclassified() {
    respond("flask", "Topic :: Internet :: WWW/HTTP", "null");

    final List<DependencyData> dependencies = refine(true, "flask\nnot-on-pypi\n");

    Assertions.assertFalse(dependencies.get(0).hasLibrary());
    Assertions.assertFalse(dependencies.get(1).hasLibrary());
  }

  @Test
  void requestsEveryPackageOnlyOnce() {
    respond("flask", "Topic :: Internet", "null");
    final AiDependencyClassifier classifier = classifier(true);

    classifier.refine(RequirementsFileParser.parse("flask==2\nnot-on-pypi\n"));
    classifier.refine(RequirementsFileParser.parse("flask==3\nnot-on-pypi\n"));

    Assertions.assertEquals(2, requests.get());
  }

  @Test
  void fallsBackToCatalogAndPausesIfPypiFails() {
    unavailable = true;
    final AiDependencyClassifier classifier = classifier(true);

    for (final String name : List.of("openai", "a", "b", "c", "d")) {
      final DependencyData dependency =
          classifier.refine(RequirementsFileParser.parse(name)).get(0);
      Assertions.assertEquals("openai".equals(name), dependency.hasLibrary());
    }

    Assertions.assertEquals(3, requests.get());
  }

  @Test
  void sendsNothingIfDisabled() {
    Assertions.assertEquals(
        List.of(AiCategory.LLM_CLIENT),
        refine(false, "openai").get(0).getLibrary().getAiCategoriesList());
    Assertions.assertEquals(0, requests.get());
  }

  private List<DependencyData> refine(final boolean enabled, final String requirements) {
    return classifier(enabled).refine(RequirementsFileParser.parse(requirements));
  }

  private AiDependencyClassifier classifier(final boolean enabled) {
    final PypiMetadataService service = new PypiMetadataService();
    service.enabled = enabled;
    service.url = "http://" + pypi.getAddress().getHostString() + ":" + pypi.getAddress().getPort();
    service.timeoutMs = 5000;
    service.objectMapper = new ObjectMapper();
    final AiDependencyClassifier classifier = new AiDependencyClassifier();
    classifier.pypiMetadataService = service;
    return classifier;
  }

  private void respond(final String name, final String classifier, final String keywordsJson) {
    responses.put(
        name,
        """
        {"info": {"name": "%s", "classifiers": ["License :: OSI Approved", "%s"], "keywords": %s}}
        """
            .formatted(name, classifier, keywordsJson));
  }
}
