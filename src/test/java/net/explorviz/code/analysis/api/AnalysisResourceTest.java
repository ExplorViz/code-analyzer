package net.explorviz.code.analysis.api;

import static io.restassured.RestAssured.given;

import io.quarkus.test.junit.QuarkusTest;
import io.restassured.http.ContentType;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests the validation of analysis requests. */
@QuarkusTest
class AnalysisResourceTest {

  @TempDir Path tempDir;

  @Test
  void rejectsAbsoluteRepoPathOutsideCloneRoot() {
    given()
        .contentType(ContentType.JSON)
        .body(Map.of("repoPath", tempDir.toAbsolutePath().toString(), "sendToRemote", false))
        .when()
        .post("/api/analysis/trigger")
        .then()
        .statusCode(400);
  }

  @Test
  void rejectsRelativeRepoPathEscapingCloneRoot() {
    given()
        .contentType(ContentType.JSON)
        .body(Map.of("repoPath", "../outside", "sendToRemote", false))
        .when()
        .post("/api/analysis/trigger")
        .then()
        .statusCode(400);
  }
}
