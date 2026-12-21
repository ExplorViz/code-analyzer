package net.explorviz.code.analysis.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.explorviz.code.analysis.service.AnalysisConfig;
import net.explorviz.code.analysis.service.ApplicationPath;
import net.explorviz.code.analysis.service.CommitSamplingPeriod;

/** Request object for triggering a Git analysis. */
public class AnalysisRequest extends BaseAnalysisRequest {

  /** Repository configurations. * */
  private String remoteStoragePath;

  private String username;
  private String password;
  private boolean analyzeAllBranches = false;

  private boolean anonymize = false;

  /** Whether method call dependencies between Java classes are analyzed with JavaParser. */
  private boolean analyzeJavaDependencies = false;

  public AnalysisRequest() {}

  public boolean isAnalyzeJavaDependencies() {
    return analyzeJavaDependencies;
  }

  public void setAnalyzeJavaDependencies(final boolean analyzeJavaDependencies) {
    this.analyzeJavaDependencies = analyzeJavaDependencies;
  }

  public String getUsername() {
    return username;
  }

  public void setUsername(final String username) {
    this.username = username;
  }

  public String getPassword() {
    return password;
  }

  public void setPassword(final String password) {
    this.password = password;
  }

  public boolean isAnalyzeAllBranches() {
    return analyzeAllBranches;
  }

  public void setAnalyzeAllBranches(final boolean analyzeAllBranches) {
    this.analyzeAllBranches = analyzeAllBranches;
  }

  public boolean isAnonymize() {
    return anonymize;
  }

  public void setAnonymize(final boolean anonymize) {
    this.anonymize = anonymize;
  }

  /**
   * Converts this request to an AnalysisConfig.
   *
   * @return The analysis configuration
   */
  public AnalysisConfig toConfig() {
    String landscapeToken = this.getLandscapeToken();
    List<ApplicationSpec> applications = this.getApplications();
    String applicationName = this.getApplicationName();
    String repoPath = this.getRepoPath();
    String applicationRoot = this.getApplicationRoot();

    final List<ApplicationPath> paths = new ArrayList<>();
    if (applications != null) {
      for (final ApplicationSpec spec : applications) {
        if (spec == null || spec.getName() == null || spec.getName().isBlank()) {
          continue;
        }
        final String root = spec.getRoot() != null ? spec.getRoot().trim() : "";
        paths.add(new ApplicationPath(spec.getName().trim(), root));
      }
    }

    final AnalysisConfig.Builder builder =
        new AnalysisConfig.Builder()
            .repoPath(Optional.ofNullable(repoPath))
            .repoRemoteUrl(Optional.ofNullable(this.getRepoRemoteUrl()))
            .gitUsername(Optional.ofNullable(username))
            .gitPassword(Optional.ofNullable(password))
            .branch(Optional.ofNullable(this.getBranch()))
            .analyzeAllBranches(analyzeAllBranches)
            .includeInAnalysisExpressions(
                Optional.ofNullable(this.getIncludeInAnalysisExpressions()))
            .excludeFromAnalysisExpressions(
                Optional.ofNullable(this.getExcludeFromAnalysisExpressions()))
            .includeDataStructures(this.isIncludeDataStructures())
            .startCommit(Optional.ofNullable(this.getStartCommit()))
            .endCommit(Optional.ofNullable(this.getEndCommit()))
            .commitAnalysisLimit(Optional.ofNullable(this.getCommitAnalysisLimit()))
            .commitSamplingInterval(Optional.ofNullable(this.getCommitSamplingInterval()))
            .commitSamplingPeriod(
                CommitSamplingPeriod.fromConfigValue(this.getCommitSamplingPeriod()))
            .maxLocForFullAnalysis(Optional.ofNullable(this.getMaxLocForFullAnalysis()))
            .firstParentCommitsOnly(this.isFirstParentCommitsOnly())
            .skipCommitsWithoutRelevantFileChanges(this.isSkipCommitsWithoutRelevantFileChanges())
            .landscapeToken(
                (landscapeToken != null && !landscapeToken.isBlank())
                    ? landscapeToken
                    : "mytokenvalue")
            .applicationRoot(Optional.ofNullable(applicationRoot))
            // Anonymized exports drop issue/PR events, so there is nothing to fetch.
            .fetchSocialData(this.isFetchSocialData() && !anonymize)
            .syncSocialWindow(this.isSyncSocialWindow())
            .socialDataTimeFrameDays(Optional.ofNullable(this.getSocialDataTimeFrameDays()))
            .fetchEndDate(Optional.ofNullable(this.getFetchEndDate()).filter(s -> !s.isEmpty()))
            .analyzeJavaDependencies(analyzeJavaDependencies);

    if (!paths.isEmpty()) {
      builder.applicationPaths(paths);
    } else {
      String resolvedName = applicationName != null ? applicationName.trim() : "";
      if (resolvedName.isEmpty()) {
        resolvedName =
            AnalysisConfig.deriveRepositoryName(
                Optional.ofNullable(repoPath), Optional.ofNullable(this.getRepoRemoteUrl()));
      }
      builder.applicationName(resolvedName).applicationRoot(Optional.ofNullable(applicationRoot));
    }
    return builder.build();
  }
}
