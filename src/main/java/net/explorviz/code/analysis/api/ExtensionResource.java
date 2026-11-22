package net.explorviz.code.analysis.api;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.Status;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Path("/api/analysis/extension")
public class ExtensionResource {

  private static final Logger LOGGER = LoggerFactory.getLogger(ExtensionResource.class);

  public record AnalysisResponse(String status, String landscapeToken) {}

  @POST
  @Path("/trigger")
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
      // TODO: Add stuff

      AnalysisResponse payload = new AnalysisResponse("completed", request.getLandscapeToken());
      LOGGER.info("Completed analysis for landscape {}", request.getLandscapeToken());
      return Response.ok(payload).build();
    } catch (Exception e) {
      LOGGER.error("Failed to process analysis request: {}", e.getMessage(), e);
      return Response.status(Status.INTERNAL_SERVER_ERROR)
          .entity("{\"error\":\"Failed to process analysis request\"}")
          .build();
    }
  }
}
