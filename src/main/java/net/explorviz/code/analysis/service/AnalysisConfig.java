package net.explorviz.code.analysis.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

/** Configuration object for Git analysis operations. */
public record AnalysisConfig(
    Optional<String> repoPath,
    Optional<String> repoRemoteUrl,
    Optional<String> gitUsername,
    Optional<String> gitPassword,
    Optional<String> branch,
    boolean analyzeAllBranches,
    Optional<String> includeInAnalysisExpressions,
    Optional<String> excludeFromAnalysisExpressions,
    List<ApplicationPath> applicationPaths,
    boolean includeDataStructures,
    Optional<String> startCommit,
    Optional<String> endCommit,
    Optional<Integer> commitAnalysisLimit,
    Optional<Integer> commitSamplingInterval,
    Optional<CommitSamplingPeriod> commitSamplingPeriod,
    Optional<Integer> maxLocForFullAnalysis,
    boolean firstParentCommitsOnly,
    boolean skipCommitsWithoutRelevantFileChanges,
    String landscapeToken,
    boolean fetchSocialData,
    boolean syncSocialWindow,
    Optional<String> fetchEndDate,
    Optional<Integer> socialDataTimeFrameDays,
    boolean analyzeJavaDependencies) {

  /**
   * Path filter passed to Git diffs: union of all application roots, or global filters when
   * appropriate.
   */
  public String pathRestrictionForDiff() {
    if (applicationPaths == null || applicationPaths.isEmpty()) {
      return includeInAnalysisExpressions().orElse("");
    }
    final boolean anyBlankRoot =
        applicationPaths.stream()
            .map(ApplicationPath::root)
            .anyMatch(r -> r == null || r.isBlank());
    if (anyBlankRoot) {
      return includeInAnalysisExpressions().orElse("");
    }
    return applicationPaths.stream()
        .map(ApplicationPath::root)
        .map(String::trim)
        .filter(r -> !r.isEmpty())
        .collect(Collectors.joining(","));
  }

  /** Map for {@link net.explorviz.code.proto.StateDataRequest} {@code application_paths}. */
  public Map<String, String> applicationPathsMap() {
    final Map<String, String> map = new LinkedHashMap<>();
    if (applicationPaths == null) {
      return map;
    }
    for (final ApplicationPath path : applicationPaths) {
      final String name = path.name() == null ? "" : path.name().trim();
      final String root = path.root() == null ? "" : path.root().trim();
      if (!name.isEmpty()) {
        map.put(name, root);
      }
    }
    return map;
  }

  /** First non-blank application name; used for JSON export folder layout. */
  public String primaryApplicationNameForExport() {
    if (applicationPaths == null) {
      return "";
    }
    return applicationPaths.stream()
        .map(ApplicationPath::name)
        .filter(n -> n != null && !n.isBlank())
        .findFirst()
        .orElse("")
        .trim();
  }

  /** Builder for AnalysisConfig. */
  public static class Builder {
    private Optional<String> repoPath = Optional.empty();
    private Optional<String> repoRemoteUrl = Optional.empty();
    private Optional<String> gitUsername = Optional.empty();
    private Optional<String> gitPassword = Optional.empty();
    private Optional<String> branch = Optional.empty();
    private boolean analyzeAllBranches = false;

    private Optional<String> includeInAnalysisExpressions = Optional.empty();
    private Optional<String> excludeFromAnalysisExpressions = Optional.empty();
    private Optional<String> applicationRoot = Optional.empty();
    private boolean includeDataStructures = true;
    private Optional<String> startCommit = Optional.empty();
    private Optional<String> endCommit = Optional.empty();
    private Optional<Integer> commitAnalysisLimit = Optional.empty();
    private Optional<Integer> commitSamplingInterval = Optional.empty();
    private Optional<CommitSamplingPeriod> commitSamplingPeriod = Optional.empty();
    private Optional<Integer> maxLocForFullAnalysis = Optional.empty();
    private boolean firstParentCommitsOnly = true;
    private boolean skipCommitsWithoutRelevantFileChanges = false;
    private String landscapeToken = "";
    private String applicationName = "";
    private List<ApplicationPath> explicitApplicationPaths;

    // Social data analysis
    private boolean fetchSocialData = false;
    private boolean syncSocialWindow = true;
    private boolean analyzeJavaDependencies = false;

    private Optional<String> fetchEndDate = Optional.empty();
    private Optional<Integer> socialDataTimeFrameDays = Optional.empty();

    public Builder repoPath(final Optional<String> repoPath) {
      this.repoPath = repoPath;
      return this;
    }

    public Builder repoRemoteUrl(final Optional<String> repoRemoteUrl) {
      this.repoRemoteUrl = repoRemoteUrl;
      return this;
    }

    public Builder gitUsername(final Optional<String> gitUsername) {
      this.gitUsername = gitUsername;
      return this;
    }

    public Builder gitPassword(final Optional<String> gitPassword) {
      this.gitPassword = gitPassword;
      return this;
    }

    public Builder branch(final Optional<String> branch) {
      this.branch = branch;
      return this;
    }

    /**
     * Whether all branches of the repository are analyzed instead of only {@link #branch}.
     *
     * @param analyzeAllBranches true to analyze all branches
     * @return this builder
     */
    public Builder analyzeAllBranches(final boolean analyzeAllBranches) {
      this.analyzeAllBranches = analyzeAllBranches;
      return this;
    }

    public Builder includeInAnalysisExpressions(
        final Optional<String> includeInAnalysisExpressions) {
      this.includeInAnalysisExpressions = includeInAnalysisExpressions;
      return this;
    }

    public Builder excludeFromAnalysisExpressions(
        final Optional<String> excludeFromAnalysisExpressions) {
      this.excludeFromAnalysisExpressions = excludeFromAnalysisExpressions;
      return this;
    }

    public Builder applicationRoot(final Optional<String> applicationRoot) {
      this.applicationRoot = applicationRoot;
      return this;
    }

    public Builder includeDataStructures(final boolean includeDataStructures) {
      this.includeDataStructures = includeDataStructures;
      return this;
    }

    public Builder startCommit(final Optional<String> startCommit) {
      this.startCommit = startCommit;
      return this;
    }

    public Builder endCommit(final Optional<String> endCommit) {
      this.endCommit = endCommit;
      return this;
    }

    public Builder commitAnalysisLimit(final Optional<Integer> commitAnalysisLimit) {
      this.commitAnalysisLimit = commitAnalysisLimit;
      return this;
    }

    public Builder commitSamplingInterval(final Optional<Integer> commitSamplingInterval) {
      this.commitSamplingInterval = commitSamplingInterval;
      return this;
    }

    public Builder commitSamplingPeriod(final Optional<CommitSamplingPeriod> commitSamplingPeriod) {
      this.commitSamplingPeriod = commitSamplingPeriod;
      return this;
    }

    public Builder maxLocForFullAnalysis(final Optional<Integer> maxLocForFullAnalysis) {
      this.maxLocForFullAnalysis = maxLocForFullAnalysis;
      return this;
    }

    public Builder firstParentCommitsOnly(final boolean firstParentCommitsOnly) {
      this.firstParentCommitsOnly = firstParentCommitsOnly;
      return this;
    }

    public Builder skipCommitsWithoutRelevantFileChanges(
        final boolean skipCommitsWithoutRelevantFileChanges) {
      this.skipCommitsWithoutRelevantFileChanges = skipCommitsWithoutRelevantFileChanges;
      return this;
    }

    public Builder landscapeToken(final String landscapeToken) {
      this.landscapeToken = landscapeToken;
      return this;
    }

    public Builder applicationName(final String applicationName) {
      this.applicationName = applicationName;
      return this;
    }

    public Builder fetchSocialData(final boolean fetchSocialData) {
      this.fetchSocialData = fetchSocialData;
      return this;
    }

    /**
     * Whether Java files are additionally parsed with JavaParser to detect method call dependencies
     * between classes. The structure of Java files is always determined by the ANTLR parser.
     */
    public Builder analyzeJavaDependencies(final boolean analyzeJavaDependencies) {
      this.analyzeJavaDependencies = analyzeJavaDependencies;
      return this;
    }

    public Builder syncSocialWindow(final boolean syncSocialWindow) {
      this.syncSocialWindow = syncSocialWindow;
      return this;
    }

    public Builder fetchEndDate(final Optional<String> fetchEndDate) {
      this.fetchEndDate = fetchEndDate;
      return this;
    }

    public Builder socialDataTimeFrameDays(final Optional<Integer> socialDataTimeFrameDays) {
      this.socialDataTimeFrameDays = socialDataTimeFrameDays;
      return this;
    }

    public Builder applicationPaths(final List<ApplicationPath> paths) {
      this.explicitApplicationPaths = paths;
      return this;
    }

    public AnalysisConfig build() {
      final List<ApplicationPath> paths;
      if (explicitApplicationPaths != null && !explicitApplicationPaths.isEmpty()) {
        paths = List.copyOf(explicitApplicationPaths);
      } else {
        paths =
            List.of(
                new ApplicationPath(
                    applicationName != null ? applicationName : "", applicationRoot.orElse("")));
      }
      return new AnalysisConfig(
          repoPath,
          repoRemoteUrl,
          gitUsername,
          gitPassword,
          branch,
          analyzeAllBranches,
          includeInAnalysisExpressions,
          excludeFromAnalysisExpressions,
          paths,
          includeDataStructures,
          startCommit,
          endCommit,
          commitAnalysisLimit,
          commitSamplingInterval,
          commitSamplingPeriod,
          maxLocForFullAnalysis,
          firstParentCommitsOnly,
          skipCommitsWithoutRelevantFileChanges,
          landscapeToken,
          fetchSocialData,
          syncSocialWindow,
          fetchEndDate,
          socialDataTimeFrameDays,
          analyzeJavaDependencies);
    }
  }

  /**
   * Returns the name of the repository extracted from the remote URL or the local path.
   *
   * @param repoPath optional local filesystem path to the repository
   * @param repoRemoteUrl optional clone URL (takes precedence over {@code repoPath})
   * @return The repository name, or an empty string if neither source yields one
   */
  public static String deriveRepositoryName(
      final Optional<String> repoPath, final Optional<String> repoRemoteUrl) {
    if (repoRemoteUrl != null && repoRemoteUrl.isPresent()) {
      String upstream = repoRemoteUrl.get();
      // remove trailing slash if present
      if (upstream.endsWith("/")) {
        upstream = upstream.substring(0, upstream.length() - 1);
      }
      // delete http(s):// or git@ in the front
      upstream = upstream.replaceFirst("^(https?://|.+@)", "");
      // replace potential .git ending
      upstream = upstream.replaceFirst("\\.git$", "");
      // find the last slash or colon
      final int lastSlash = upstream.lastIndexOf('/');
      final int lastColon = upstream.lastIndexOf(':');
      final int lastSeparator = Math.max(lastSlash, lastColon);
      if (lastSeparator != -1) {
        return upstream.substring(lastSeparator + 1);
      }
      return upstream;
    } else if (repoPath != null && repoPath.isPresent()) {
      String pathStr = repoPath.get();
      // remove trailing slash if present
      if (pathStr.endsWith("/") || pathStr.endsWith("\\")) {
        pathStr = pathStr.substring(0, pathStr.length() - 1);
      }
      // handle both / and \
      final int lastSlash = Math.max(pathStr.lastIndexOf('/'), pathStr.lastIndexOf('\\'));
      if (lastSlash != -1) {
        return pathStr.substring(lastSlash + 1);
      }
      return pathStr;
    }
    return "";
  }

  /**
   * Returns the name of the repository extracted from the remote URL or the local path.
   *
   * @return The repository name, or an empty string if not found.
   */
  public String getRepositoryName() {
    return deriveRepositoryName(repoPath, repoRemoteUrl);
  }
}
