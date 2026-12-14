package net.explorviz.code.analysis.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import net.explorviz.code.proto.ClassData;
import net.explorviz.code.proto.ClassType;
import net.explorviz.code.proto.CommitData;
import net.explorviz.code.proto.FileData;
import net.explorviz.code.proto.FunctionData;
import net.explorviz.code.proto.Language;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class JsonToProtoConverterTest {

  private ObjectMapper objectMapper;
  private JsonToProtoConverter converter;

  @BeforeEach
  void setUp() {
    objectMapper = new ObjectMapper();
    converter = new JsonToProtoConverter();
    converter.objectMapper = objectMapper;
  }

  @Test
  void toCommitData_throwsOnNullJson() {
    assertThrows(
        NullPointerException.class,
        () -> converter.toCommitData(null, "token", "repo", "main"));
  }

  @Test
  void toCommitData_mapsAllFieldsCorrectly() throws Exception {
    String jsonStr =
        """
        {
          "landscapeToken": "tok-123",
          "repositoryName": "my-repo",
          "branchName": "develop",
          "commitId": "abc123",
          "parentCommitId": "def456",
          "authorDate": "2026-01-15T10:30:00Z",
          "commitDate": "2026-01-15T11:00:00.500Z",
          "author": {
            "landscapeToken": "tok-123",
            "repositoryName": "my-repo",
            "gitUsername": "jdoe",
            "email": "jdoe@example.com",
            "contributorId": "contrib-1",
            "githubLogin": "johndoe",
            "avatarUrl": "https://example.com/avatar.png"
          },
          "tags": ["v1.0", "", "  ", 42, "release"],
          "parentCommitIds": ["def456", "ghi789"],
          "addedFiles": [{"filePath": "src/A.java", "fileHash": "h1"}],
          "modifiedFiles": [{"filePath": "src/B.java", "fileHash": "h2"}],
          "deletedFiles": [{"filePath": "src/Old.java", "fileHash": "h3"}],
          "unchangedFiles": [{"filePath": "src/C.java", "fileHash": "h4"}],
          "renamedFiles": [
            {
              "similarity": 95,
              "oldFile": {"filePath": "src/Prev.java", "fileHash": "h5"},
              "newFile": {"filePath": "src/Curr.java", "fileHash": "h6"}
            }
          ],
          "analysisFileCount": 42
        }
        """;

    CommitData result =
        converter.toCommitData(
            objectMapper.readTree(jsonStr), "fallback-tok", "fallback-repo", "fallback-branch");

    assertEquals("tok-123", result.getLandscapeToken());
    assertEquals("my-repo", result.getRepositoryName());
    assertEquals("develop", result.getBranchName());
    assertEquals("abc123", result.getCommitId());
    assertEquals("def456", result.getParentCommitId());

    Instant expectedAuthorDate = Instant.parse("2026-01-15T10:30:00Z");
    assertEquals(expectedAuthorDate.getEpochSecond(), result.getAuthorDate().getSeconds());
    Instant expectedCommitDate = Instant.parse("2026-01-15T11:00:00.500Z");
    assertEquals(expectedCommitDate.getEpochSecond(), result.getCommitDate().getSeconds());
    assertEquals(expectedCommitDate.getNano(), result.getCommitDate().getNanos());

    assertTrue(result.hasAuthor());
    assertEquals("jdoe", result.getAuthor().getGitUsername());
    assertEquals("jdoe@example.com", result.getAuthor().getEmail());

    assertEquals(List.of("v1.0", "release"), result.getTagsList());
    assertEquals(List.of("def456", "ghi789"), result.getParentCommitIdsList());

    assertEquals(1, result.getAddedFilesCount());
    assertEquals(1, result.getModifiedFilesCount());
    assertEquals(1, result.getDeletedFilesCount());
    assertEquals(1, result.getUnchangedFilesCount());
    assertEquals(1, result.getRenamedFilesCount());
    assertEquals(95, result.getRenamedFiles(0).getSimilarity());
    assertEquals("src/Prev.java", result.getRenamedFiles(0).getOldFile().getFilePath());
    assertEquals("src/Curr.java", result.getRenamedFiles(0).getNewFile().getFilePath());
    assertEquals(42, result.getAnalysisFileCount());
  }

  @Test
  void toCommitData_usesFallbacksAndComputesAnalysisFileCount() throws Exception {
    String jsonStr =
        """
        {
          "landscapeToken": "   ",
          "authorDate": "not-a-timestamp",
          "commitDate": "",
          "addedFiles": [{"filePath": "a.java", "fileHash": "1"}],
          "modifiedFiles": [{"filePath": "b.java", "fileHash": "2"}],
          "unchangedFiles": [{"filePath": "c.java", "fileHash": "3"}],
          "deletedFiles": [{"filePath": "d.java", "fileHash": "4"}]
        }
        """;

    CommitData result =
        converter.toCommitData(objectMapper.readTree(jsonStr), "fb-tok", "fb-repo", "main");

    assertEquals("fb-tok", result.getLandscapeToken());
    assertEquals("fb-repo", result.getRepositoryName());
    assertEquals("main", result.getBranchName());
    assertFalse(result.hasAuthorDate());
    assertFalse(result.hasCommitDate());
    assertFalse(result.hasAuthor());
    assertEquals(3, result.getAnalysisFileCount());
  }

  @Test
  void loadFileDataForCommit_throwsOnInvalidArguments(@TempDir Path tempDir) throws Exception {
    JsonNode emptyJson = objectMapper.readTree("{}");

    assertThrows(
        NullPointerException.class,
        () -> converter.loadFileDataForCommit(null, emptyJson, "tok", "repo"));
    assertThrows(
        NullPointerException.class,
        () -> converter.loadFileDataForCommit(tempDir, null, "tok", "repo"));

    Path nonExistent = tempDir.resolve("does-not-exist");
    assertThrows(
        IllegalArgumentException.class,
        () -> converter.loadFileDataForCommit(nonExistent, emptyJson, "tok", "repo"));
  }

  @Test
  void loadFileDataForCommit_resolvesDirectAndFallbackAndDeduplicates(@TempDir Path appDir)
      throws Exception {
    // 1. Direct path: <appDir>/src/App.java_hash1.json
    Path directFile = appDir.resolve("src/App.java_hash1.json");
    Files.createDirectories(directFile.getParent());
    Files.writeString(
        directFile,
        """
        {
          "language": "JAVA",
          "packageName": "net.explorviz.app",
          "importNames": ["java.util.List"],
          "lastEditor": "alice",
          "addedLines": 10,
          "modifiedLines": 2,
          "deletedLines": 1,
          "metrics": {"loc": 100, "ignored": "not-a-number"},
          "classes": [
            {
              "name": "App",
              "type": "CLASS",
              "modifiers": ["public"],
              "fields": [{"name": "id", "type": "int", "modifiers": ["private"]}],
              "functions": [
                {
                  "name": "run",
                  "returnType": "void",
                  "isConstructor": false,
                  "parameters": [{"name": "arg", "type": "String", "modifiers": ["final"]}],
                  "outgoingMethodCalls": ["helper"],
                  "startLine": 10,
                  "endLine": 25
                }
              ]
            }
          ]
        }
        """);

    // 2. Fallback hash-suffix path in a nested folder (does not match filePath directly)
    Path nestedFile = appDir.resolve("nested/other/Renamed_hash2.json");
    Files.createDirectories(nestedFile.getParent());
    Files.writeString(nestedFile, """
        { "language": "TS" }
        """);

    // Commit report references hash1 twice (added + modified) -> should deduplicate,
    // hash2 in renamedFiles.newFile -> should resolve via hash fallback,
    // hash3 missing on disk -> should be skipped gracefully.
    JsonNode commitReport =
        objectMapper.readTree(
            """
            {
              "addedFiles": [
                {"filePath": "src/App.java", "fileHash": "hash1"},
                {"filePath": "src/Missing.java", "fileHash": "hash3"}
              ],
              "modifiedFiles": [
                {"filePath": "src/App.java", "fileHash": "hash1"}
              ],
              "renamedFiles": [
                {
                  "oldFile": {"filePath": "old/Old.ts", "fileHash": "oldHash"},
                  "newFile": {"filePath": "different/New.ts", "fileHash": "hash2"}
                }
              ]
            }
            """);

    List<FileData> files =
        converter.loadFileDataForCommit(appDir, commitReport, "fb-tok", "fb-repo");

    assertEquals(2, files.size());

    FileData appFile = files.getFirst();
    assertEquals("fb-tok", appFile.getLandscapeToken());
    assertEquals("fb-repo", appFile.getRepositoryName());
    assertEquals("hash1", appFile.getFileHash());
    assertEquals("src/App.java", appFile.getFilePath());
    assertEquals(Language.JAVA, appFile.getLanguage());
    assertEquals("net.explorviz.app", appFile.getPackageName());
    assertEquals(100.0, appFile.getMetricsMap().get("loc"));
    assertFalse(appFile.getMetricsMap().containsKey("ignored"));
    assertEquals(1, appFile.getClassesCount());

    ClassData cls = appFile.getClasses(0);
    assertEquals("App", cls.getName());
    assertEquals(ClassType.CLASS, cls.getType());
    assertEquals(1, cls.getFieldsCount());
    assertEquals(1, cls.getFunctionsCount());

    FunctionData fn = cls.getFunctions(0);
    assertEquals("run", fn.getName());
    assertEquals(10, fn.getStartLine());
    assertEquals(25, fn.getEndLine());

    FileData renamedFile = files.get(1);
    assertEquals("hash2", renamedFile.getFileHash());
    assertEquals(Language.TYPESCRIPT, renamedFile.getLanguage());
  }

  @ParameterizedTest
  @CsvSource({
      "C#, CSHARP",
      "C_SHARP, CSHARP",
      "C++, CPP",
      "JS, JAVASCRIPT",
      "TS, TYPESCRIPT",
      "java, JAVA",
      "UNKNOWN_LANG, LANGUAGE_UNSPECIFIED"
  })
  void loadFileDataForCommit_mapsLanguageAliases(
      String rawLanguage, Language expected, @TempDir Path appDir) throws IOException {
    Path fileJson = appDir.resolve("test_h1.json");
    Files.writeString(fileJson, "{\"language\": \"" + rawLanguage + "\"}");

    JsonNode commitReport =
        objectMapper.readTree(
            """
            { "addedFiles": [{"filePath": "test", "fileHash": "h1"}] }
            """);

    List<FileData> files = converter.loadFileDataForCommit(appDir, commitReport, "tok", "repo");
    assertEquals(1, files.size());
    assertEquals(expected, files.getFirst().getLanguage());
  }
}
