package net.explorviz.code.analysis.service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.explorviz.code.proto.AnalysisConfiguration;
import net.explorviz.code.proto.AnalysisRunData;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

class AnalysisRunReportTest {

  private static final Instant START_TIME = Instant.parse("2026-12-15T10:15:30.123456789Z");

  @Test
  void reportsTheCompleteConfiguration() {
    final AnalysisConfig config =
        new AnalysisConfig.Builder()
            .repoRemoteUrl(Optional.of("https://example.org/group/project.git"))
            .gitUsername(Optional.of("analyst"))
            .gitPassword(Optional.of("secret-password"))
            .branch(Optional.of("develop"))
            .analyzeAllBranches(true)
            .includeInAnalysisExpressions(Optional.of("src/**"))
            .excludeFromAnalysisExpressions(Optional.of("**/test/**"))
            .applicationPaths(
                List.of(new ApplicationPath("frontend", "web"), new ApplicationPath("api", "")))
            .includeDataStructures(false)
            .startCommit(Optional.of("abc"))
            .endCommit(Optional.of("def"))
            .commitAnalysisLimit(Optional.of(100))
            .commitSamplingInterval(Optional.of(5))
            .commitSamplingPeriod(Optional.of(CommitSamplingPeriod.WEEK))
            .maxLocForFullAnalysis(Optional.of(5000))
            .firstParentCommitsOnly(false)
            .skipCommitsWithoutRelevantFileChanges(true)
            .landscapeToken("token")
            .fetchSocialData(true)
            .syncSocialWindow(false)
            .fetchEndDate(Optional.of("2026-12-01"))
            .socialDataTimeFrameDays(Optional.of(30))
            .build();

    final AnalysisRunData run =
        AnalysisRunReport.create(
            config, "api", "develop", "https://example.org/group/project.git", START_TIME);

    Assertions.assertEquals("token", run.getLandscapeToken());
    Assertions.assertEquals("project", run.getRepositoryName());
    Assertions.assertEquals(START_TIME.getEpochSecond(), run.getStartTime().getSeconds());
    Assertions.assertEquals(START_TIME.getNano(), run.getStartTime().getNanos());

    final AnalysisConfiguration configuration = run.getConfiguration();
    Assertions.assertEquals("api", configuration.getRunMode());
    Assertions.assertEquals("", configuration.getRepositoryPath());
    Assertions.assertEquals(
        "https://example.org/group/project.git", configuration.getRepositoryUrl());
    Assertions.assertEquals("develop", configuration.getBranch());
    Assertions.assertTrue(configuration.getAnalyzeAllBranches());
    Assertions.assertEquals("src/**", configuration.getIncludeExpressions());
    Assertions.assertEquals("**/test/**", configuration.getExcludeExpressions());
    Assertions.assertEquals(
        Map.of("frontend", "web", "api", ""), configuration.getApplicationPathsMap());
    Assertions.assertFalse(configuration.getIncludeDataStructures());
    Assertions.assertEquals("abc", configuration.getStartCommit());
    Assertions.assertEquals("def", configuration.getEndCommit());
    Assertions.assertEquals(100, configuration.getCommitAnalysisLimit());
    Assertions.assertEquals(5, configuration.getCommitSamplingInterval());
    Assertions.assertEquals("WEEK", configuration.getCommitSamplingPeriod());
    Assertions.assertEquals(5000, configuration.getMaxLocForFullAnalysis());
    Assertions.assertFalse(configuration.getFirstParentCommitsOnly());
    Assertions.assertTrue(configuration.getSkipCommitsWithoutRelevantFileChanges());
    Assertions.assertFalse(configuration.getAnonymized());
    Assertions.assertTrue(configuration.getFetchSocialData());
    Assertions.assertFalse(configuration.getSyncSocialWindow());
    Assertions.assertEquals("2026-12-01", configuration.getFetchEndDate());
    Assertions.assertEquals(30, configuration.getSocialDataTimeFrameDays());
    Assertions.assertFalse(run.toString().contains("secret-password"));
    Assertions.assertFalse(run.toString().contains("analyst"));
  }

  @Test
  void leavesOutTheCredentialsOfTheRepositoryUrl() {
    final AnalysisConfig config =
        new AnalysisConfig.Builder()
            .repoRemoteUrl(Optional.of("https://gitlab-ci-token:job-token@gitlab.example.org/g/p"))
            .landscapeToken("token")
            .build();

    final AnalysisRunData run =
        AnalysisRunReport.create(
            config,
            "ci",
            "main",
            "https://gitlab-ci-token:job-token@gitlab.example.org/g/p",
            START_TIME);

    Assertions.assertEquals(
        "https://gitlab.example.org/g/p", run.getConfiguration().getRepositoryUrl());
    Assertions.assertFalse(run.toString().contains("job-token"));
    Assertions.assertFalse(run.toString().contains("gitlab-ci-token"));
  }

  @Test
  void keepsUrlsWithoutCredentials() {
    Assertions.assertEquals(
        "https://github.com/org/project",
        AnalysisRunReport.withoutUserInfo("https://github.com/org/project"));
    Assertions.assertEquals("", AnalysisRunReport.withoutUserInfo(""));
  }

  @Test
  void leavesOutOptionsThatAreNotConfigured() {
    final AnalysisConfig config =
        new AnalysisConfig.Builder()
            .repoPath(Optional.of("/repos/project"))
            .applicationName("project")
            .landscapeToken("token")
            .build();

    final AnalysisConfiguration configuration =
        AnalysisRunReport.create(config, "ci", "main", "", START_TIME).getConfiguration();

    Assertions.assertEquals("/repos/project", configuration.getRepositoryPath());
    Assertions.assertEquals("", configuration.getRepositoryUrl());
    Assertions.assertEquals("", configuration.getCommitSamplingPeriod());
    Assertions.assertFalse(configuration.hasCommitAnalysisLimit());
    Assertions.assertFalse(configuration.hasCommitSamplingInterval());
    Assertions.assertFalse(configuration.hasMaxLocForFullAnalysis());
    Assertions.assertFalse(configuration.hasSocialDataTimeFrameDays());
  }
}
