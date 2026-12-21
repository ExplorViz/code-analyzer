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

  /** Static dependency analysis (Java only). * */
  private boolean analyzeImports;

  private boolean analyzeExtends;
  private boolean analyzeImplements;
  private boolean analyzeCalls;
  private boolean analyzeUsesType;
  private String packageFilter;

  public AnalysisRequest() {}

  public boolean isAnalyzeImports() {
    return analyzeImports;
  }

  public void setAnalyzeImports(final boolean analyzeImports) {
    this.analyzeImports = analyzeImports;
  }

  public boolean isAnalyzeExtends() {
    return analyzeExtends;
  }

  public void setAnalyzeExtends(final boolean analyzeExtends) {
    this.analyzeExtends = analyzeExtends;
  }

  public boolean isAnalyzeImplements() {
    return analyzeImplements;
  }

  public void setAnalyzeImplements(final boolean analyzeImplements) {
    this.analyzeImplements = analyzeImplements;
  }

  public boolean isAnalyzeCalls() {
    return analyzeCalls;
  }

  public void setAnalyzeCalls(final boolean analyzeCalls) {
    this.analyzeCalls = analyzeCalls;
  }

  public boolean isAnalyzeUsesType() {
    return analyzeUsesType;
  }

  public void setAnalyzeUsesType(final boolean analyzeUsesType) {
    this.analyzeUsesType = analyzeUsesType;
  }

  public String getPackageFilter() {
    return packageFilter;
  }

  public void setPackageFilter(final String packageFilter) {
    this.packageFilter = packageFilter;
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
            .analyzeImports(analyzeImports)
            .analyzeExtends(analyzeExtends)
            .analyzeImplements(analyzeImplements)
            .analyzeCalls(analyzeCalls)
            .analyzeUsesType(analyzeUsesType)
            .packageFilterExpressions(
                Optional.ofNullable(packageFilter).filter(s -> !s.isBlank()));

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
