package net.explorviz.code.analysis.service;

import com.google.protobuf.Timestamp;
import java.time.Instant;
import java.util.regex.Pattern;
import net.explorviz.code.proto.AnalysisConfiguration;
import net.explorviz.code.proto.AnalysisRunData;

/** Builds the record of an analysis run that is sent to the receiver of the analysis data. */
/* package */ final class AnalysisRunReport {

  /** User info of a URL such as {@code https://user:token@host/...}, as CI clone URLs carry it. */
  private static final Pattern URL_USER_INFO =
      Pattern.compile("^([a-zA-Z][a-zA-Z0-9+.-]*://)[^/@]*@");

  private AnalysisRunReport() {}

  /**
   * Builds the record of an analysis run. The git credentials are left out.
   *
   * @param config configuration of the run
   * @param runMode "api" or "ci"
   * @param branch the (first) analyzed branch
   * @param repositoryUrl the remote URL of the repository, or an empty string. Its user info (user
   *     name and password or token) is left out
   * @param startTime when the run started
   * @return the analysis run
   */
  /* package */ static AnalysisRunData create(
      final AnalysisConfig config,
      final String runMode,
      final String branch,
      final String repositoryUrl,
      final Instant startTime) {
    final AnalysisConfiguration.Builder configuration =
        AnalysisConfiguration.newBuilder()
            .setRunMode(runMode)
            .setRepositoryPath(config.repoPath().orElse(""))
            .setRepositoryUrl(withoutUserInfo(repositoryUrl))
            .setBranch(branch)
            .setAnalyzeAllBranches(config.analyzeAllBranches())
            .setIncludeExpressions(config.includeInAnalysisExpressions().orElse(""))
            .setExcludeExpressions(config.excludeFromAnalysisExpressions().orElse(""))
            .putAllApplicationPaths(config.applicationPathsMap())
            .setIncludeDataStructures(config.includeDataStructures())
            .setStartCommit(config.startCommit().orElse(""))
            .setEndCommit(config.endCommit().orElse(""))
            .setCommitSamplingPeriod(config.commitSamplingPeriod().map(Enum::name).orElse(""))
            .setFirstParentCommitsOnly(config.firstParentCommitsOnly())
            .setSkipCommitsWithoutRelevantFileChanges(
                config.skipCommitsWithoutRelevantFileChanges())
            .setFetchSocialData(config.fetchSocialData())
            .setSyncSocialWindow(config.syncSocialWindow())
            .setFetchEndDate(config.fetchEndDate().orElse(""))
            .setAnalyzeJavaDependencies(config.analyzeJavaDependencies());
    config.commitAnalysisLimit().ifPresent(configuration::setCommitAnalysisLimit);
    config.commitSamplingInterval().ifPresent(configuration::setCommitSamplingInterval);
    config.maxLocForFullAnalysis().ifPresent(configuration::setMaxLocForFullAnalysis);
    config.socialDataTimeFrameDays().ifPresent(configuration::setSocialDataTimeFrameDays);

    return AnalysisRunData.newBuilder()
        .setLandscapeToken(config.landscapeToken())
        .setRepositoryName(config.getRepositoryName())
        .setStartTime(
            Timestamp.newBuilder()
                .setSeconds(startTime.getEpochSecond())
                .setNanos(startTime.getNano())
                .build())
        .setConfiguration(configuration)
        .build();
  }

  /* package */ static String withoutUserInfo(final String url) {
    return URL_USER_INFO.matcher(url).replaceFirst("$1");
  }
}
