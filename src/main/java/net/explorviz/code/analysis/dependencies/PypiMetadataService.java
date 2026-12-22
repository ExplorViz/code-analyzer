package net.explorviz.code.analysis.dependencies;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Looks up the metadata of Python packages on PyPI. Every package is requested only once. If PyPI
 * cannot be reached, lookups are paused, so that an analysis is not slowed down by every package.
 */
@ApplicationScoped
public class PypiMetadataService {

  private static final Logger LOGGER = LoggerFactory.getLogger(PypiMetadataService.class);

  private static final String TOPIC_PREFIX = "Topic :: ";
  private static final int HTTP_OK = 200;
  private static final int HTTP_NOT_FOUND = 404;
  private static final int FAILURES_UNTIL_PAUSE = 3;
  private static final long PAUSE_NANOS = Duration.ofMinutes(5).toNanos();

  @ConfigProperty(name = "explorviz.gitanalysis.pypi.enabled", defaultValue = "true")
  /* package */ boolean enabled;

  @ConfigProperty(name = "explorviz.gitanalysis.pypi.url", defaultValue = "https://pypi.org")
  /* package */ String url;

  @ConfigProperty(name = "explorviz.gitanalysis.pypi.timeout-ms", defaultValue = "10000")
  /* package */ long timeoutMs;

  @Inject /* package */ ObjectMapper objectMapper;

  private final HttpClient httpClient =
      HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build();

  private final Map<String, CompletableFuture<Optional<PypiMetadata>>> lookups =
      new ConcurrentHashMap<>();
  private final AtomicInteger consecutiveFailures = new AtomicInteger();
  private volatile long lastFailureNanos;

  /**
   * Looks up a package without blocking.
   *
   * @param packageName the normalized package name
   * @return the metadata, or empty if the package is not on PyPI or PyPI cannot be reached; never
   *     completes exceptionally
   */
  public CompletableFuture<Optional<PypiMetadata>> find(final String packageName) {
    if (!enabled) {
      return CompletableFuture.completedFuture(Optional.empty());
    }
    final CompletableFuture<Optional<PypiMetadata>> known = lookups.get(packageName);
    if (known != null) {
      return known;
    }
    if (isPaused()) {
      return CompletableFuture.completedFuture(Optional.empty());
    }
    final CompletableFuture<Optional<PypiMetadata>> lookup = new CompletableFuture<>();
    final CompletableFuture<Optional<PypiMetadata>> concurrent =
        lookups.putIfAbsent(packageName, lookup);
    if (concurrent != null) {
      return concurrent;
    }
    request(packageName)
        .whenComplete(
            (metadata, error) -> {
              if (error == null) {
                consecutiveFailures.set(0);
                lookup.complete(metadata);
              } else {
                // Not remembered, so that the package is looked up again later
                lookups.remove(packageName, lookup);
                registerFailure(packageName, error);
                lookup.complete(Optional.empty());
              }
            });
    return lookup;
  }

  private CompletableFuture<Optional<PypiMetadata>> request(final String packageName) {
    final HttpRequest request =
        HttpRequest.newBuilder(URI.create(url + "/pypi/" + packageName + "/json"))
            .header("Accept", "application/json")
            // Responses list all releases and can have several megabytes
            .header("Accept-Encoding", "gzip")
            .header("User-Agent", "explorviz-code-analyzer")
            .build();
    return httpClient
        .sendAsync(request, HttpResponse.BodyHandlers.ofByteArray())
        .orTimeout(timeoutMs, TimeUnit.MILLISECONDS)
        .thenApply(this::readResponse);
  }

  private Optional<PypiMetadata> readResponse(final HttpResponse<byte[]> response) {
    if (response.statusCode() == HTTP_NOT_FOUND) {
      return Optional.empty();
    }
    if (response.statusCode() != HTTP_OK) {
      throw new IllegalStateException("Unexpected status " + response.statusCode());
    }
    try (InputStream body = decode(response)) {
      final JsonNode info = objectMapper.readTree(body).path("info");
      final List<String> topics = new ArrayList<>();
      for (final JsonNode classifier : info.path("classifiers")) {
        if (classifier.asText().startsWith(TOPIC_PREFIX)) {
          topics.add(classifier.asText().substring(TOPIC_PREFIX.length()));
        }
      }
      // Keywords can be null, which asText() would turn into the string "null"
      final String keywords = info.path("keywords").textValue();
      return Optional.of(
          new PypiMetadata(
              info.path("name").textValue(), topics, keywords == null ? "" : keywords));
    } catch (final IOException e) {
      throw new CompletionException(e);
    }
  }

  private static InputStream decode(final HttpResponse<byte[]> response) throws IOException {
    final InputStream body = new ByteArrayInputStream(response.body());
    final boolean compressed =
        response
            .headers()
            .firstValue("Content-Encoding")
            .filter("gzip"::equalsIgnoreCase)
            .isPresent();
    return compressed ? new GZIPInputStream(body) : body;
  }

  private boolean isPaused() {
    return consecutiveFailures.get() >= FAILURES_UNTIL_PAUSE
        && System.nanoTime() - lastFailureNanos < PAUSE_NANOS;
  }

  private void registerFailure(final String packageName, final Throwable error) {
    lastFailureNanos = System.nanoTime();
    LOGGER
        .atDebug()
        .addArgument(packageName)
        .addArgument(error::toString)
        .log("PyPI lookup of {} failed: {}");
    if (consecutiveFailures.incrementAndGet() == FAILURES_UNTIL_PAUSE) {
      LOGGER
          .atWarn()
          .addArgument(url)
          .addArgument(error::toString)
          .log("Cannot reach {}, AI libraries are only classified by the catalog for now: {}");
    }
  }
}
