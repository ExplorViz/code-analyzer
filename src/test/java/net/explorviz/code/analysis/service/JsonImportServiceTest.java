package net.explorviz.code.analysis.service;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import net.explorviz.code.analysis.export.GrpcExporter;
import net.explorviz.code.proto.CommitData;
import net.explorviz.code.proto.FileData;
import net.explorviz.code.proto.StateData;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class JsonImportServiceTest {

  @Mock private GrpcExporter grpcExporter;
  @Mock private JsonToProtoConverter jsonToProtoConverter;

  private JsonImportService service;

  @BeforeEach
  void setUp() {
    service = new JsonImportService();
    service.runModeProperty = "api";
    service.grpcExporter = grpcExporter;
    service.objectMapper = new ObjectMapper();
    service.jsonToProtoConverter = jsonToProtoConverter;
  }

  @Test
  void persistFromLocalPath_singleApp_freshLandscape_persistsAllCommitsInOrder(
      @TempDir Path tempDir) throws Exception {
    Path repoDir = tempDir.resolve("my-repo");
    Path appDir = repoDir.resolve("app-one");
    Files.createDirectories(appDir);

    writeCommitReport(appDir, "c1", 0, "main", "tok-1");
    writeCommitReport(appDir, "c2", 1, "main", "tok-1");

    when(grpcExporter.getStateData(
            eq("my-repo"),
            eq("main"),
            eq("tok-1"),
            eq(Map.of("my-repo", "my-repo")),
            eq(""),
            eq(true)))
        .thenReturn(StateData.newBuilder().setCommitId("").build());

    CommitData commit1 = CommitData.newBuilder().setCommitId("c1").build();
    CommitData commit2 = CommitData.newBuilder().setCommitId("c2").build();
    List<FileData> files1 = List.of(FileData.newBuilder().setFilePath("A.java").build());
    List<FileData> files2 = List.of(FileData.newBuilder().setFilePath("B.java").build());

    when(jsonToProtoConverter.toCommitData(any(), eq("tok-1"), eq("my-repo"), eq("main")))
        .thenReturn(commit1, commit2);
    when(jsonToProtoConverter.loadFileDataForCommit(eq(appDir), any(), eq("tok-1"), eq("my-repo")))
        .thenReturn(files1)
        .thenReturn(files2);

    service.persistFromLocalPath(repoDir.toString());

    InOrder inOrder = inOrder(grpcExporter);
    inOrder.verify(grpcExporter).persistCommit(commit1);
    inOrder.verify(grpcExporter).persistFilesBatch(files1);
    inOrder.verify(grpcExporter).persistCommit(commit2);
    inOrder.verify(grpcExporter).persistFilesBatch(files2);
  }

  @Test
  void persistFromLocalPath_incrementalImport_resumesAfterPersistedCommit(@TempDir Path tempDir)
      throws Exception {
    Path repoDir = tempDir.resolve("my-repo");
    Path appDir = repoDir.resolve("app-one");
    Files.createDirectories(appDir);

    writeCommitReport(appDir, "c1", 0, "main", "tok-1");
    writeCommitReport(appDir, "c2", 1, "main", "tok-1");
    writeCommitReport(appDir, "c3", 2, "main", "tok-1");

    // Remote state already has c2 (index 1) -> should only persist index 2
    when(grpcExporter.getStateData(
            anyString(), anyString(), anyString(), anyMap(), anyString(), anyBoolean()))
        .thenReturn(StateData.newBuilder().setCommitId("c2").build());

    CommitData commit3 = CommitData.newBuilder().setCommitId("c3").build();
    when(jsonToProtoConverter.toCommitData(any(), eq("tok-1"), eq("my-repo"), eq("main")))
        .thenReturn(commit3);
    when(jsonToProtoConverter.loadFileDataForCommit(eq(appDir), any(), eq("tok-1"), eq("my-repo")))
        .thenReturn(List.of());

    service.persistFromLocalPath(repoDir.toString());

    verify(grpcExporter, times(1)).persistCommit(commit3);
    verify(grpcExporter, times(1)).persistFilesBatch(List.of());
  }

  @Test
  void persistFromLocalPath_multipleAppsAndCiMode_mapsEachAppAndPassesCiFlag(@TempDir Path tempDir)
      throws Exception {
    service.runModeProperty = "ci";

    Path repoDir = tempDir.resolve("multi-repo");
    Path appA = repoDir.resolve("app-a");
    Path appB = repoDir.resolve("app-b");
    Files.createDirectories(appA);
    Files.createDirectories(appB);

    writeCommitReport(appA, "a1", 0, "main", "tok-multi");
    writeCommitReport(appB, "b1", 0, "main", "tok-multi");

    when(grpcExporter.getStateData(
            anyString(), anyString(), anyString(), anyMap(), anyString(), anyBoolean()))
        .thenReturn(StateData.newBuilder().setCommitId("").build());
    when(jsonToProtoConverter.toCommitData(any(), anyString(), anyString(), anyString()))
        .thenReturn(CommitData.getDefaultInstance());
    when(jsonToProtoConverter.loadFileDataForCommit(any(), any(), anyString(), anyString()))
        .thenReturn(List.of());

    service.persistFromLocalPath(repoDir.toString());

    verify(grpcExporter)
        .getStateData(
            eq("multi-repo"),
            eq("main"),
            eq("tok-multi"),
            eq(Map.of("app-a", "multi-repo", "app-b", "multi-repo")),
            eq(""),
            eq(false));
    verify(grpcExporter, times(2)).persistCommit(any());
  }

  @Test
  void persistFromLocalPath_throwsWhenPathDoesNotExist(@TempDir Path tempDir) {
    String missing = tempDir.resolve("missing").toString();
    assertThrows(IllegalArgumentException.class, () -> service.persistFromLocalPath(missing));
  }

  @Test
  void persistFromLocalPath_throwsWhenRepoDirIsEmpty(@TempDir Path tempDir) throws Exception {
    Path emptyRepo = tempDir.resolve("empty-repo");
    Files.createDirectories(emptyRepo);

    IllegalArgumentException ex =
        assertThrows(
            IllegalArgumentException.class,
            () -> service.persistFromLocalPath(emptyRepo.toString()));
    assertTrue(ex.getMessage().contains("at least one app directory"));
  }

  @Test
  void persistFromLocalPath_throwsWhenRepoDirContainsRegularFile(@TempDir Path tempDir)
      throws Exception {
    Path repoDir = tempDir.resolve("bad-repo");
    Files.createDirectories(repoDir);
    Files.writeString(repoDir.resolve("stray.json"), "{}");

    IllegalArgumentException ex =
        assertThrows(
            IllegalArgumentException.class, () -> service.persistFromLocalPath(repoDir.toString()));
    assertTrue(ex.getMessage().contains("non-directory entry"));
  }

  @Test
  void persistFromLocalPath_throwsWhenAppDirContainsNonJsonFile(@TempDir Path tempDir)
      throws Exception {
    Path repoDir = tempDir.resolve("repo");
    Path appDir = repoDir.resolve("app");
    Files.createDirectories(appDir);
    Files.writeString(appDir.resolve("notes.txt"), "not json");

    IllegalArgumentException ex =
        assertThrows(
            IllegalArgumentException.class, () -> service.persistFromLocalPath(repoDir.toString()));
    assertTrue(ex.getMessage().contains("Only .json files are allowed"));
  }

  @Test
  void persistFromLocalPath_throwsWhenBranchNameOrTokenMissing(@TempDir Path tempDir)
      throws Exception {
    Path repoDir = tempDir.resolve("repo");
    Path appDir = repoDir.resolve("app");
    Files.createDirectories(appDir);
    Files.writeString(
        appDir.resolve("CommitReport_c1_1.json"),
        """
        {"landscapeToken": "tok-1"}
        """);

    IllegalArgumentException ex =
        assertThrows(
            IllegalArgumentException.class, () -> service.persistFromLocalPath(repoDir.toString()));
    assertTrue(ex.getMessage().contains("branchName"));
  }

  @Test
  void persistFromUpload_validZip_extractsAndPersists(@TempDir Path tempDir) throws Exception {
    Path zipPath = tempDir.resolve("export.zip");
    String commitJson =
        """
        {"branchName": "main", "landscapeToken": "tok-zip", "commitId": "z1"}
        """;
    createZip(zipPath, Map.of("zip-repo/app1/CommitReport_z1_0.json", commitJson));

    when(grpcExporter.getStateData(
            eq("zip-repo"),
            eq("main"),
            eq("tok-zip"),
            eq(Map.of("zip-repo", "zip-repo")),
            eq(""),
            eq(true)))
        .thenReturn(StateData.newBuilder().setCommitId("").build());
    when(jsonToProtoConverter.toCommitData(any(), eq("tok-zip"), eq("zip-repo"), eq("main")))
        .thenReturn(CommitData.newBuilder().setCommitId("z1").build());
    when(jsonToProtoConverter.loadFileDataForCommit(any(), any(), eq("tok-zip"), eq("zip-repo")))
        .thenReturn(List.of());

    service.persistFromUpload(zipPath);

    verify(grpcExporter, times(1)).persistCommit(any());
  }

  @Test
  void persistFromUpload_emptyZip_throws(@TempDir Path tempDir) throws Exception {
    Path zipPath = tempDir.resolve("empty.zip");
    createZip(zipPath, Map.of());

    IllegalArgumentException ex =
        assertThrows(IllegalArgumentException.class, () -> service.persistFromUpload(zipPath));
    assertTrue(ex.getMessage().contains("contained no files"));
    verify(grpcExporter, never()).getStateData(any(), any(), any(), any(), any(), anyBoolean());
  }

  @Test
  void persistFromUpload_tooShallowEntry_throws(@TempDir Path tempDir) throws Exception {
    Path zipPath = tempDir.resolve("shallow.zip");
    createZip(zipPath, Map.of("repo/CommitReport_c1_1.json", "{}"));

    IllegalArgumentException ex =
        assertThrows(IllegalArgumentException.class, () -> service.persistFromUpload(zipPath));
    assertTrue(ex.getMessage().contains("<repo-level>/<app-level>/<file.json>"));
  }

  @Test
  void persistFromUpload_multipleTopLevelDirs_throws(@TempDir Path tempDir) throws Exception {
    Path zipPath = tempDir.resolve("multi-root.zip");
    createZip(
        zipPath,
        Map.of(
            "repoA/app/CommitReport_c1_1.json", "{}",
            "repoB/app/CommitReport_c2_1.json", "{}"));

    IllegalArgumentException ex =
        assertThrows(IllegalArgumentException.class, () -> service.persistFromUpload(zipPath));
    assertTrue(ex.getMessage().contains("share top-level directory"));
  }

  @Test
  void persistFromUpload_zipSlipPathTraversal_throws(@TempDir Path tempDir) throws Exception {
    Path zipPath = tempDir.resolve("zipslip.zip");
    createZip(zipPath, Map.of("../../evil.json", "{}"));

    IllegalArgumentException ex =
        assertThrows(IllegalArgumentException.class, () -> service.persistFromUpload(zipPath));
    assertTrue(ex.getMessage().contains("Unsafe zip entry path"));
  }

  private static void writeCommitReport(
      Path appDir, String commitId, int index, String branchName, String token) throws IOException {
    String json =
        """
        {
          "commitId": "%s",
          "branchName": "%s",
          "landscapeToken": "%s"
        }
        """
            .formatted(commitId, branchName, token);
    Files.writeString(appDir.resolve("CommitReport_" + commitId + "_" + index + ".json"), json);
  }

  private static void createZip(Path zipPath, Map<String, String> entries) throws IOException {
    try (OutputStream fos = Files.newOutputStream(zipPath);
        ZipOutputStream zos = new ZipOutputStream(fos, StandardCharsets.UTF_8)) {
      for (Map.Entry<String, String> e : entries.entrySet()) {
        zos.putNextEntry(new ZipEntry(e.getKey()));
        zos.write(e.getValue().getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
      }
    }
  }
}
