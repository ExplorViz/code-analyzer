package net.explorviz.code.analysis.service;

import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.explorviz.code.analysis.export.DataExporter;
import net.explorviz.code.proto.AiCategory;
import net.explorviz.code.proto.CommitData;
import net.explorviz.code.proto.DependencyData;
import net.explorviz.code.proto.FileData;
import net.explorviz.code.proto.Language;
import net.explorviz.code.proto.StateData;
import net.explorviz.code.proto.TrackableResourceEvent;
import org.eclipse.jgit.api.Git;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

// Dependencies of requirements files are exported with the file data.
@QuarkusTest
class AnalysisServiceDependencyTest {

  @Inject AnalysisService analysisService;

  @TempDir File repoDir;

  @Test
  void exportsDependenciesOfRequirementsFiles() throws Exception {
    try (Git git = Git.init().setDirectory(repoDir).setInitialBranch("main").call()) {
      Files.writeString(
          repoDir.toPath().resolve("requirements.txt"),
          """
          # LLM support
          langchain-openai==0.2.0
          flask>=3.0
          """);
      Files.writeString(repoDir.toPath().resolve("notes.txt"), "openai\n");
      git.add().addFilepattern(".").call();
      git.commit().setMessage("initial").setSign(false).call();
    }

    final RecordingExporter exporter = new RecordingExporter();
    analysisService.analyzeAndSendRepo(
        new AnalysisConfig.Builder()
            .repoPath(Optional.of(repoDir.getAbsolutePath()))
            .landscapeToken("dependency-test")
            .applicationName("dependency-test")
            .fetchSocialData(false)
            .syncSocialWindow(false)
            .build(),
        exporter);

    final FileData requirements = exporter.file("requirements.txt");
    Assertions.assertEquals(Language.PLAINTEXT, requirements.getLanguage());
    Assertions.assertEquals(2, requirements.getDependenciesCount());

    final DependencyData langchain = requirements.getDependencies(0);
    Assertions.assertEquals("langchain-openai", langchain.getName());
    Assertions.assertEquals("==0.2.0", langchain.getVersionSpecifier());
    Assertions.assertEquals(2, langchain.getLine());
    Assertions.assertEquals("LangChain", langchain.getLibrary().getName());
    Assertions.assertEquals(
        List.of(AiCategory.LLM_FRAMEWORK), langchain.getLibrary().getAiCategoriesList());

    final DependencyData flask = requirements.getDependencies(1);
    Assertions.assertEquals("flask", flask.getName());
    Assertions.assertFalse(flask.hasLibrary());

    Assertions.assertEquals(0, exporter.file("notes.txt").getDependenciesCount());
  }

  private static final class RecordingExporter implements DataExporter {
    private final List<FileData> files = Collections.synchronizedList(new ArrayList<>());

    private FileData file(final String path) {
      synchronized (files) {
        return files.stream()
            .filter(file -> path.equals(file.getFilePath()))
            .findFirst()
            .orElseThrow(() -> new AssertionError("File was not exported: " + path));
      }
    }

    @Override
    public StateData getStateData(
        final String repositoryName,
        final String branchName,
        final String token,
        final Map<String, String> applicationPaths,
        final String repositoryUrl,
        final boolean skipLatestCommitLookup) {
      return StateData.newBuilder().build();
    }

    @Override
    public void persistFile(final FileData fileData) {
      files.add(fileData);
    }

    @Override
    public void persistCommit(final CommitData commitData) {
      // not needed
    }

    @Override
    public void persistTrackableResourceEvent(final TrackableResourceEvent event) {
      // not needed
    }

    @Override
    public boolean isRemote() {
      return false;
    }

    @Override
    public boolean isInvalidCommitHash(final String hash) {
      return false;
    }
  }
}
