package net.explorviz.code.analysis.api;

import io.smallrye.common.annotation.Blocking;
import io.smallrye.common.annotation.NonBlocking;
import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import net.explorviz.code.analysis.export.DataExporter;
import net.explorviz.code.analysis.export.GrpcExporter;
import net.explorviz.code.analysis.service.AnalysisConfig;
import net.explorviz.code.analysis.service.ConcurrentAnalysisService;
import net.explorviz.code.analysis.service.LocalRepositoryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.time.Duration;
import java.util.Comparator;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.nio.file.Path;
import java.util.stream.Stream;

@jakarta.ws.rs.Path("/api/analysis/extension")
public class ExtensionResource {

  private static final Logger LOGGER = LoggerFactory.getLogger(ExtensionResource.class);

  @Inject /* default */ ConcurrentAnalysisService analysisService;

  @Inject /* default */ GrpcExporter grpcExporter;

  @Inject /* default */ LocalRepositoryService localRepositoryService;


  public record AnalysisResponse(String status, String landscapeToken) {
  }

  @POST
  @jakarta.ws.rs.Path("/trigger")
  @Blocking
  @Consumes(MediaType.MULTIPART_FORM_DATA)
  @Produces(MediaType.APPLICATION_JSON)
  public Response triggerAnalysis(final ExtensionRequest request) {
    if (request == null || request.getBundle() == null) {
      LOGGER.error("Request body or bundle file is null or invalid");
      return Response.status(Status.BAD_REQUEST)
          .entity("{\"error\":\"Bundle file is required\"}")
          .build();
    }

    try {
      Path bundleFile = request.getBundle().uploadedFile();
      Path targetDir = localRepositoryService.getCloneRoot().resolve(sanitizeSegment(request.getLandscapeToken()));

      cloneBundleToDirectory(bundleFile, targetDir);

      final String repoInfo =
          request.getRepoPath() != null
              ? request.getRepoPath()
              : "unknown";
      LOGGER.info("📥 Received analysis request for repository: {}", repoInfo);

      // Status is tracked under the token of the config, which falls back to a default token.
      final AnalysisConfig config = request.toConfig();
      final String landscapeToken = config.landscapeToken();

      final DataExporter exporter = grpcExporter;

      // Queuing marks the analysis as pending; its final status is set by the queue.
      final Optional<CompletableFuture<Void>> job =
          analysisService.analyzeAndSendRepoAsync(config, exporter);
      if (job.isEmpty()) {
        return Response.status(Response.Status.CONFLICT)
            .entity(
                "{\"error\":\"An analysis for landscapeToken="
                    + landscapeToken
                    + " is already queued or running. Wait for it to finish or cancel it first.\"}")
            .build();
      }

      AnalysisResponse payload = new AnalysisResponse("dispatched", landscapeToken);
      LOGGER.info("Dispatched analysis for landscape {}", landscapeToken);
      return Response.status(Status.ACCEPTED).entity(payload).build();
    } catch (Exception e) {
      LOGGER.error("Failed to process analysis request: {}", e.getMessage(), e);
      return Response.status(Status.INTERNAL_SERVER_ERROR)
          .entity("{\"error\":\"Failed to process analysis request\"}")
          .build();
    }
  }

  private void cloneBundleToDirectory(final Path bundleFile, final Path targetDir)
      throws IOException, InterruptedException {
    if (Files.exists(targetDir)) {
      deleteRecursively(targetDir);
    }

    Files.createDirectories(targetDir.getParent());

    ProcessBuilder pb = new ProcessBuilder(
        "git",
        "clone",
        bundleFile.toAbsolutePath().toString(),
        targetDir.toAbsolutePath().toString()
    );

    Process process = pb.start();
    String output = new String(process.getInputStream().readAllBytes());
    int exitCode = process.waitFor();

    if (exitCode != 0) {
      throw new IOException("git clone failed (exit " + exitCode + "): " + output.trim());
    }
  }

  private void deleteRecursively(final Path root) throws IOException {
    try (Stream<Path> walk = Files.walk(root)) {
      for (Path path : walk.sorted(Comparator.reverseOrder()).toList()) {
        Files.deleteIfExists(path);
      }
    }
  }

  private String sanitizeSegment(final String value) {
    if (value == null || value.isBlank()) {
      return "default";
    }
    return value.replaceAll("[^a-zA-Z0-9._-]", "_");
  }
}
