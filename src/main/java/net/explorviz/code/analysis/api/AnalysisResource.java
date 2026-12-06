package net.explorviz.code.analysis.api;

import jakarta.inject.Inject;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.sse.Sse;
import jakarta.ws.rs.sse.SseEventSink;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import net.explorviz.code.analysis.export.AnonymizingExporter;
import net.explorviz.code.analysis.export.DataExporter;
import net.explorviz.code.analysis.export.GrpcExporter;
import net.explorviz.code.analysis.export.JsonExporter;
import net.explorviz.code.analysis.export.Pseudonymizer;
import net.explorviz.code.analysis.service.AnalysisCancellationResult;
import net.explorviz.code.analysis.service.AnalysisConfig;
import net.explorviz.code.analysis.service.AnalysisStatusService;
import net.explorviz.code.analysis.service.ConcurrentAnalysisService;
import net.explorviz.code.analysis.service.JsonImportService;
import net.explorviz.code.analysis.service.LocalRepositoryService;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.resteasy.reactive.RestForm;
import org.jboss.resteasy.reactive.multipart.FileUpload;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** REST resource for triggering Git analysis operations. */
@Path("/api/analysis")
public class AnalysisResource {

  private static final Logger LOGGER = LoggerFactory.getLogger(AnalysisResource.class);

  @ConfigProperty(name = "explorviz.gitanalysis.send-to-remote", defaultValue = "true")
  /* default */ boolean sendToRemoteProperty;

  @ConfigProperty(name = "explorviz.gitanalysis.export-target-path")
  /* default */ Optional<String> exportTargetPath;

  @Inject /* default */ ConcurrentAnalysisService analysisService;

  @Inject /* default */ GrpcExporter grpcExporter;

  @Inject /* default */ Pseudonymizer pseudonymizer;

  @Inject /* default */ AnalysisStatusService analysisStatusService;

  @Inject /* default */ LocalRepositoryService localRepositoryService;

  @Inject /* default */ JsonImportService jsonImportService;

  public record ApplicationConfig(String name, String root) {}

  public record LocalJsonImportRequest(
      String folderPath,
      String landscapeToken,
      boolean sendToRemote,
      List<ApplicationConfig> applications) {}

  public static class JsonImportMultipartForm {
    @RestForm("file") public FileUpload file;
  }


  /**
   * Triggers a Git repository analysis with the provided configuration. The request is queued and
   * processed asynchronously to handle concurrent requests safely.
   *
   * @param request The analysis request containing configuration
   * @return Response indicating the request was accepted (202) or an error occurred
   */
  @POST
  @Path("/trigger")
  @Consumes(MediaType.APPLICATION_JSON)
  @Produces(MediaType.TEXT_PLAIN)
  public Response triggerAnalysis(final AnalysisRequest request) {
    if (request == null) {
      LOGGER.error("Request body is null or invalid");
      return Response.status(Response.Status.BAD_REQUEST)
          .entity("Request body is required")
          .build();
    }

    final String requestedRepoPath = request.getRepoPath();
    if (requestedRepoPath != null && !requestedRepoPath.isBlank()) {
      try {
        // Callers may only analyze repositories below the clone root, not arbitrary host paths.
        localRepositoryService.resolveRelativeRepositoryPath(requestedRepoPath);
      } catch (IOException | InvalidPathException e) {
        LOGGER.warn(
            "Rejecting analysis request for repoPath {}: {}", requestedRepoPath, e.getMessage());
        return Response.status(Response.Status.BAD_REQUEST)
            .entity("repoPath must point to a repository inside the local clone folder")
            .build();
      }
    }

    try {
      final String repoInfo =
          request.getRepoPath() != null
              ? request.getRepoPath()
              : (request.getRepoRemoteUrl() != null ? request.getRepoRemoteUrl() : "unknown");
      LOGGER.info("📥 Received analysis request for repository: {}", repoInfo);

      // Status is tracked under the token of the config, which falls back to a default token.
      final AnalysisConfig config = request.toConfig();
      final String landscapeToken = config.landscapeToken();

      DataExporter exporter;
      if (request.isSendToRemote()) {
        exporter = grpcExporter;
      } else {
        exporter =
            new JsonExporter(config.getRepositoryName(), config.primaryApplicationNameForExport(), exportTargetPath
                .orElse(null));
      }
      if (request.isAnonymize()) {
        exporter = new AnonymizingExporter(exporter, pseudonymizer);
      }

      // Queuing marks the analysis as pending; its final status is set by the queue.
      final Optional<CompletableFuture<Void>> job =
          analysisService.analyzeAndSendRepoAsync(config, exporter);
      if (job.isEmpty()) {
        return Response.status(Response.Status.CONFLICT)
            .entity(
                "An analysis for landscapeToken="
                    + landscapeToken
                    + " is already queued or running. Wait for it to finish or cancel it first.")
            .build();
      }

      LOGGER.info("✅ Analysis request queued for repository: {}", repoInfo);
      return Response.status(Response.Status.ACCEPTED)
          .entity("Analysis request accepted and queued for processing")
          .build();

    } catch (Exception e) {
      LOGGER.error("❌ Failed to queue analysis request: {}", e.getMessage(), e);
      return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
          .entity("Failed to queue analysis request: " + e.getMessage())
          .build();
    }
  }

  @DELETE
  @Path("/cancel/{landscapeToken}")
  @Produces(MediaType.TEXT_PLAIN)
  public Response cancelAnalysis(@PathParam("landscapeToken") final String landscapeToken) {
    final AnalysisCancellationResult result = analysisService.cancelAnalysis(landscapeToken);
    return switch (result) {
      case CANCELLED -> Response.ok("Analysis cancellation requested").build();
      case NOT_FOUND ->
          Response.status(Response.Status.NOT_FOUND)
              .entity("No analysis job found for landscapeToken=" + landscapeToken)
              .build();
      case ALREADY_TERMINAL ->
          Response.status(Response.Status.CONFLICT)
              .entity(
                  "Analysis job is already in a terminal state for landscapeToken="
                      + landscapeToken)
              .build();
    };
  }

  @GET
  @Path("/local-repositories")
  @Produces(MediaType.APPLICATION_JSON)
  public Response getLocalRepositories() {
    try {
      return Response.ok(localRepositoryService.listRepositories()).build();
    } catch (IOException exception) {
      LOGGER.error("Failed to list local repositories: {}", exception.getMessage(), exception);
      return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
          .entity("Failed to list local repositories")
          .build();
    }
  }

  @GET
  @Path("/status/{landscapeToken}")
  @Produces(MediaType.TEXT_PLAIN)
  public Response getStatusByLandscapeToken(
      @PathParam("landscapeToken") final String landscapeToken) {
    return analysisStatusService
        .getStatus(landscapeToken)
        .map(status -> Response.ok(status).build())
        .orElseGet(
            () ->
                Response.status(Response.Status.NOT_FOUND)
                    .entity("No analysis status found for landscapeToken=" + landscapeToken)
                    .build());
  }

  @GET
  @Path("/state/{landscapeToken}")
  @Produces(MediaType.APPLICATION_JSON)
  public Response getStateByLandscapeToken(
      @PathParam("landscapeToken") final String landscapeToken) {
    return analysisStatusService
        .getState(landscapeToken)
        .map(state -> Response.ok(state).build())
        .orElseGet(
            () ->
                Response.status(Response.Status.NOT_FOUND)
                    .entity("No analysis state found for landscapeToken=" + landscapeToken)
                    .build());
  }

  @GET
  @Path("/state/stream/{landscapeToken}")
  @Produces(MediaType.SERVER_SENT_EVENTS)
  public void streamStateByLandscapeToken(
      @PathParam("landscapeToken") final String landscapeToken,
      final SseEventSink eventSink,
      final Sse sse) {
    analysisStatusService.subscribeToStateUpdates(landscapeToken, eventSink, sse);
  }

  @POST
  @Path("/import-path")
  @Consumes(MediaType.APPLICATION_JSON)
  @Produces(MediaType.TEXT_PLAIN)
  public Response importFromLocalPath(
      final LocalJsonImportRequest request,
      @Context final HttpHeaders headers
  ) {
    try {
      jsonImportService.persistFromLocalPath(request.folderPath().trim());

      return Response.ok().build(); // TODO: Catch errors etc.
    } catch (IOException exception) {
      LOGGER.error("Failed import from local path: {}", exception.getMessage(), exception);
      return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
          .entity("Failed import from local path")
          .build();
    }
  }

  @POST
  @Path("/import-upload")
  @Consumes(MediaType.MULTIPART_FORM_DATA)
  @Produces(MediaType.TEXT_PLAIN)
  public Response importFromUpload(final JsonImportMultipartForm form) {
    LOGGER.info("File: {}", form != null ? form.file : null);

    if (form == null || form.file == null) {
      return Response.status(Status.BAD_REQUEST)
          .entity("Missing .zip file in 'file'.")
          .build();
    }

    final FileUpload zipUpload = form.file;
    final String fileName = zipUpload.fileName();
    if (fileName == null || !fileName.toLowerCase(Locale.ROOT).endsWith(".zip")) {
      return Response.status(Status.BAD_REQUEST)
          .entity("Uploaded file must be a .zip archive")
          .build();
    }

    final java.nio.file.Path zipPath = zipUpload.uploadedFile();

    try {
      jsonImportService.persistFromUpload(zipPath);
      return Response.ok("Persisted ZIP archive successfully").build();
    } catch (IllegalArgumentException e) {
      return Response.status(Status.BAD_REQUEST)
          .entity(e.getMessage())
          .build();
    } catch (IOException e) {
      return Response.status(Status.INTERNAL_SERVER_ERROR)
          .entity("Failed to read uploaded ZIP archive: " + e.getMessage())
          .build();
    }
  }
}
