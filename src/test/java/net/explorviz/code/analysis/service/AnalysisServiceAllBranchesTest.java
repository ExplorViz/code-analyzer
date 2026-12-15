package net.explorviz.code.analysis.service;

import io.quarkus.arc.ClientProxy;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import net.explorviz.code.analysis.export.DataExporter;
import net.explorviz.code.proto.AnalysisRunData;
import net.explorviz.code.proto.CommitData;
import net.explorviz.code.proto.FileData;
import net.explorviz.code.proto.FileIdentifier;
import net.explorviz.code.proto.StateData;
import net.explorviz.code.proto.TrackableResourceEvent;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.ResetCommand;
import org.eclipse.jgit.lib.CommitBuilder;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.ObjectInserter;
import org.eclipse.jgit.lib.PersonIdent;
import org.eclipse.jgit.lib.RefUpdate;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.lib.TreeFormatter;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Analyzes all branches of a repository and replays the reported commits the way landscape-service
 * does, see {@link AnalysisServiceCommitGraphTest}.
 *
 * <pre>
 *   R ── M1 ── M2 ────────── MG ── T    main
 *         │     └─ X1         │         a-topic
 *         └─ F1 ── F2 ────────┘         feature (merged into main, still exists)
 *             └─ G1                     experiment
 *                                       merged: points to M2, has no commits of its own
 *                                       origin/remote-only: remote-tracking branch, points to O1
 *   M1 ── O1
 * </pre>
 */
@QuarkusTest
class AnalysisServiceAllBranchesTest {

  @Inject AnalysisService analysisService;

  @TempDir File repoDir;

  private Git git;
  private final Map<String, String> commits = new LinkedHashMap<>();

  @BeforeEach
  void createRepository() throws Exception {
    git = Git.init().setDirectory(repoDir).setInitialBranch("main").call();
    commit("R", 1000, Map.of("a.txt", "a1"));
    commit("M1", 2000, Map.of("a.txt", "a2"), "R");
    commit("M2", 3000, Map.of("a.txt", "a3"), "M1");
    commit("X1", 3500, Map.of("a.txt", "a3", "x.txt", "x1"), "M2");
    commit("F1", 2500, Map.of("a.txt", "a2", "f.txt", "f1"), "M1");
    commit("F2", 4000, Map.of("a.txt", "a2", "f.txt", "f2"), "F1");
    commit("G1", 4500, Map.of("f.txt", "f1", "g.txt", "g1"), "F1");
    commit("MG", 5000, Map.of("a.txt", "a3", "f.txt", "f2"), "M2", "F2");
    commit("T", 6000, Map.of("a.txt", "a4", "f.txt", "f2"), "MG");
    commit("O1", 7000, Map.of("a.txt", "a2", "o.txt", "o1"), "M1");

    updateRef(Constants.R_HEADS + "main", "T");
    updateRef(Constants.R_HEADS + "a-topic", "X1");
    updateRef(Constants.R_HEADS + "feature", "F2");
    updateRef(Constants.R_HEADS + "experiment", "G1");
    updateRef(Constants.R_HEADS + "merged", "M2");
    updateRef(Constants.R_REMOTES + "origin/remote-only", "O1");
    updateRef(Constants.R_REMOTES + "origin/main", "M2");
    git.reset().setMode(ResetCommand.ResetType.HARD).setRef("main").call();
  }

  @Test
  void analyzesOnlyTheCurrentBranchByDefault() throws Exception {
    final RecordingExporter exporter = analyze(builder(false).analyzeAllBranches(false), false);

    Assertions.assertEquals(
        Map.of("main", names("R", "M1", "M2", "F1", "F2", "MG", "T")),
        commitsByBranch(exporter.commits));
  }

  @Test
  void reportsEveryCommitOfAllBranchesOnce() throws Exception {
    final RecordingExporter exporter = analyze(builder(false), false);

    Assertions.assertEquals(
        Map.of(
            "main", names("R", "M1", "M2", "F1", "F2", "MG", "T"),
            "a-topic", names("X1"),
            "experiment", names("G1"),
            "remote-only", names("O1")),
        commitsByBranch(exporter.commits));
    assertReplayMatchesGit(exporter.commits, Set.of());
    // The first commit of a branch is linked to the commit of the branch it forked from.
    Assertions.assertEquals(commits.get("F1"), report(exporter.commits, "G1").getParentCommitId());
  }

  @Test
  void reportsFirstParentChainsOfAllBranches() throws Exception {
    final RecordingExporter exporter = analyze(builder(true), false);

    // F1 is part of experiment and feature and belongs to the branch that is analyzed first.
    Assertions.assertEquals(
        Map.of(
            "main", names("R", "M1", "M2", "MG", "T"),
            "a-topic", names("X1"),
            "experiment", names("F1", "G1"),
            "feature", names("F2"),
            "remote-only", names("O1")),
        commitsByBranch(exporter.commits));
    assertReplayMatchesGit(exporter.commits, Set.of());
    Assertions.assertEquals(commits.get("F1"), report(exporter.commits, "F2").getParentCommitId());
  }

  @Test
  void appliesCommitLimitToEachBranch() throws Exception {
    final RecordingExporter exporter =
        analyze(builder(true).commitAnalysisLimit(Optional.of(1)), false);

    Assertions.assertEquals(
        Map.of(
            "main", names("T"),
            "a-topic", names("X1"),
            "experiment", names("G1"),
            "feature", names("F2"),
            "remote-only", names("O1")),
        commitsByBranch(exporter.commits));
    assertReplayMatchesGit(exporter.commits, Set.of());
  }

  @Test
  void appliesStartAndEndCommitToPrimaryBranchOnly() throws Exception {
    final RecordingExporter exporter =
        analyze(
            builder(true)
                .startCommit(Optional.of(commits.get("M2")))
                .endCommit(Optional.of(commits.get("MG"))),
            false);

    Assertions.assertEquals(
        Map.of(
            "main", names("M2", "MG"),
            "a-topic", names("X1"),
            "experiment", names("F1", "G1"),
            "feature", names("F2"),
            "remote-only", names("O1")),
        commitsByBranch(exporter.commits));
    assertReplayMatchesGit(exporter.commits, Set.of());
  }

  @Test
  void resumesEveryBranchFromItsPersistedState() throws Exception {
    final RecordingExporter exporter = new RecordingExporter(true);
    exporter.persistedCommitByBranch.put("main", commits.get("M2"));
    exporter.persistedCommitByBranch.put("experiment", commits.get("F1"));
    // The branch was rewritten since the last analysis.
    exporter.persistedCommitByBranch.put("a-topic", commits.get("O1"));

    final AnalysisService service = ClientProxy.unwrap(analysisService);
    final String runMode = service.runModeProperty;
    service.runModeProperty = "ci";
    try {
      service.analyzeAndSendRepo(builder(true).build(), exporter);
    } finally {
      service.runModeProperty = runMode;
    }

    Assertions.assertEquals(
        Map.of(
            "main", names("MG", "T"),
            "a-topic", names("X1"),
            "experiment", names("G1"),
            "feature", names("F2"),
            "remote-only", names("O1")),
        commitsByBranch(exporter.commits));
    assertReplayMatchesGit(exporter.commits, Set.of("R", "M1", "M2", "F1"));
    // The primary branch is analyzed first, branches without own commits are left out.
    Assertions.assertEquals(
        List.of("main", "a-topic", "experiment", "feature", "remote-only"), exporter.stateRequests);
    // A single run is recorded for all branches, before the first commit is reported.
    Assertions.assertEquals(1, exporter.analysisRuns.size());
    final AnalysisRunData analysisRun = exporter.analysisRuns.getFirst();
    Assertions.assertEquals("ci", analysisRun.getConfiguration().getRunMode());
    Assertions.assertEquals("main", analysisRun.getConfiguration().getBranch());
    Assertions.assertTrue(analysisRun.getConfiguration().getAnalyzeAllBranches());
    Assertions.assertTrue(analysisRun.getStartTime().getSeconds() > 0);
    // Commits of other branches that were persisted earlier are used as diff base.
    Assertions.assertEquals(commits.get("M2"), report(exporter.commits, "X1").getParentCommitId());
    Assertions.assertEquals(commits.get("F1"), report(exporter.commits, "F2").getParentCommitId());
    Assertions.assertEquals(commits.get("M1"), report(exporter.commits, "O1").getParentCommitId());
  }

  private RecordingExporter analyze(final AnalysisConfig.Builder builder, final boolean remote)
      throws Exception {
    final RecordingExporter exporter = new RecordingExporter(remote);
    analysisService.analyzeAndSendRepo(builder.build(), exporter);
    return exporter;
  }

  private AnalysisConfig.Builder builder(final boolean firstParentCommitsOnly) {
    return new AnalysisConfig.Builder()
        .repoPath(Optional.of(repoDir.getAbsolutePath()))
        .landscapeToken("all-branches-test")
        .applicationName("all-branches-test")
        .fetchSocialData(false)
        .syncSocialWindow(false)
        .analyzeAllBranches(true)
        .firstParentCommitsOnly(firstParentCommitsOnly);
  }

  private Map<String, Set<String>> commitsByBranch(final List<CommitData> reports) {
    final Map<String, Set<String>> commitsByBranch = new HashMap<>();
    for (final CommitData report : reports) {
      Assertions.assertTrue(
          commitsByBranch
              .computeIfAbsent(report.getBranchName(), ignored -> new java.util.HashSet<>())
              .add(nameOf(report.getCommitId())),
          nameOf(report.getCommitId()) + " was reported twice");
    }
    return commitsByBranch;
  }

  /**
   * Replays the reports like landscape-service: copy the files of the first reported parent, then
   * apply deleted, added and modified files.
   */
  private void assertReplayMatchesGit(
      final List<CommitData> reports, final Set<String> persistedBeforehand) throws Exception {
    final Map<String, Map<String, String>> receiverState = new HashMap<>();
    for (final String name : persistedBeforehand) {
      receiverState.put(commits.get(name), treeOf(commits.get(name)));
    }

    for (final CommitData report : reports) {
      final Map<String, String> state =
          new TreeMap<>(
              receiverState.getOrDefault(report.getParentCommitId(), Collections.emptyMap()));
      report.getDeletedFilesList().forEach(file -> state.remove(file.getFilePath()));
      for (final FileIdentifier file : report.getAddedFilesList()) {
        state.put(file.getFilePath(), file.getFileHash());
      }
      for (final FileIdentifier file : report.getModifiedFilesList()) {
        state.put(file.getFilePath(), file.getFileHash());
      }

      final String name = nameOf(report.getCommitId());
      Assertions.assertEquals(
          treeOf(report.getCommitId()),
          state,
          "Replayed state of "
              + name
              + " differs from git (parent "
              + nameOf(report.getParentCommitId())
              + ")");
      Assertions.assertFalse(
          receiverState.containsKey(report.getCommitId()), name + " was reported twice");
      receiverState.put(report.getCommitId(), state);
    }
  }

  private Map<String, String> treeOf(final String commitHash) throws Exception {
    final Map<String, String> files = new TreeMap<>();
    final Repository repository = git.getRepository();
    try (RevWalk revWalk = new RevWalk(repository);
        TreeWalk treeWalk = new TreeWalk(repository)) {
      treeWalk.addTree(revWalk.parseCommit(ObjectId.fromString(commitHash)).getTree());
      treeWalk.setRecursive(true);
      while (treeWalk.next()) {
        files.put(treeWalk.getPathString(), treeWalk.getObjectId(0).getName());
      }
    }
    return files;
  }

  private CommitData report(final List<CommitData> reports, final String name) {
    return reports.stream()
        .filter(report -> report.getCommitId().equals(commits.get(name)))
        .findFirst()
        .orElseThrow();
  }

  private Set<String> names(final String... names) {
    return Set.of(names);
  }

  private String nameOf(final String hash) {
    return commits.entrySet().stream()
        .filter(entry -> entry.getValue().equals(hash))
        .map(Map.Entry::getKey)
        .findFirst()
        .orElse(hash);
  }

  private void updateRef(final String refName, final String commitName) throws Exception {
    final RefUpdate refUpdate = git.getRepository().updateRef(refName);
    refUpdate.setNewObjectId(ObjectId.fromString(commits.get(commitName)));
    refUpdate.forceUpdate();
  }

  private void commit(
      final String name,
      final int commitTime,
      final Map<String, String> files,
      final String... parents)
      throws Exception {
    final Repository repository = git.getRepository();
    try (ObjectInserter inserter = repository.newObjectInserter()) {
      final TreeFormatter tree = new TreeFormatter();
      for (final Map.Entry<String, String> file : new TreeMap<>(files).entrySet()) {
        final ObjectId blobId =
            inserter.insert(Constants.OBJ_BLOB, file.getValue().getBytes(StandardCharsets.UTF_8));
        tree.append(file.getKey(), FileMode.REGULAR_FILE, blobId);
      }

      final PersonIdent ident =
          new PersonIdent(
              "Test",
              "test@example.com",
              java.time.Instant.ofEpochSecond(commitTime),
              java.time.ZoneOffset.UTC);
      final CommitBuilder commitBuilder = new CommitBuilder();
      commitBuilder.setTreeId(inserter.insert(tree));
      commitBuilder.setAuthor(ident);
      commitBuilder.setCommitter(ident);
      commitBuilder.setMessage(name);
      final List<ObjectId> parentIds = new ArrayList<>();
      for (final String parent : parents) {
        parentIds.add(ObjectId.fromString(commits.get(parent)));
      }
      commitBuilder.setParentIds(parentIds);
      final ObjectId commitId = inserter.insert(commitBuilder);
      inserter.flush();
      commits.put(name, commitId.getName());
    }
  }

  private static final class RecordingExporter implements DataExporter {
    private final boolean remote;
    private final List<CommitData> commits = Collections.synchronizedList(new ArrayList<>());
    private final List<String> stateRequests = new ArrayList<>();
    private final List<AnalysisRunData> analysisRuns = new ArrayList<>();
    private final Map<String, String> persistedCommitByBranch = new HashMap<>();

    private RecordingExporter(final boolean remote) {
      this.remote = remote;
    }

    @Override
    public StateData getStateData(
        final String repositoryName,
        final String branchName,
        final String token,
        final Map<String, String> applicationPaths,
        final String repositoryUrl,
        final boolean skipLatestCommitLookup) {
      stateRequests.add(branchName);
      return StateData.newBuilder()
          .setCommitId(persistedCommitByBranch.getOrDefault(branchName, ""))
          .build();
    }

    @Override
    public void persistAnalysisRun(final AnalysisRunData analysisRun) {
      analysisRuns.add(analysisRun);
    }

    @Override
    public void persistFile(final FileData fileData) {
      // not needed
    }

    @Override
    public void persistCommit(final CommitData commitData) {
      commits.add(commitData);
    }

    @Override
    public void persistTrackableResourceEvent(final TrackableResourceEvent event) {
      // not needed
    }

    @Override
    public boolean isRemote() {
      return remote;
    }

    @Override
    public boolean isInvalidCommitHash(final String hash) {
      return false;
    }
  }
}
