package net.explorviz.code.analysis.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.explorviz.code.analysis.service.AnalysisConfig;
import net.explorviz.code.analysis.service.ApplicationPath;
import net.explorviz.code.analysis.service.CommitSamplingPeriod;
import org.jboss.resteasy.reactive.RestForm;
import org.jboss.resteasy.reactive.multipart.FileUpload;

public class ExtensionRequest extends BaseAnalysisRequest {

  @RestForm("bundle")
  private FileUpload bundle;

  @RestForm("applicationsJson")
  private String applicationsJson;

  public ExtensionRequest() {}

  public FileUpload getBundle() {
    return bundle;
  }

  public void setBundle(final FileUpload bundle) {
    this.bundle = bundle;
  }

  public String getApplicationsJson() {
    return applicationsJson;
  }

  public void setApplicationsJson(final String applicationsJson) {
    this.applicationsJson = applicationsJson;
  }

  /**
   * Converts this request to an AnalysisConfig.
   *
   * @return The analysis configuration
   */
  public AnalysisConfig toConfig() throws JsonProcessingException {
    String landscapeToken = this.getLandscapeToken();
    String applicationName = this.getApplicationName();
    String repoPath = this.getRepoPath();
    String applicationRoot = this.getApplicationRoot();

    List<ApplicationSpec> effectiveApps = super.getApplications();
    if ((effectiveApps == null || effectiveApps.isEmpty())
        && this.applicationsJson != null
        && !this.applicationsJson.isBlank()) {
      ObjectMapper mapper = new ObjectMapper();
      effectiveApps =
          mapper.readValue(this.applicationsJson, new TypeReference<List<ApplicationSpec>>() {});
    }

    final List<ApplicationPath> paths = new ArrayList<>();
    if (effectiveApps != null) {
      for (final ApplicationSpec spec : effectiveApps) {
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
            .repoRemoteUrl(Optional.ofNullable(this.getRepoRemoteUrl()).filter(s -> !s.isBlank()))
            .gitUsername(Optional.empty())
            .gitPassword(Optional.empty())
            .branch(Optional.ofNullable(this.getBranch()))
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
            .fetchSocialData(this.isFetchSocialData())
            .syncSocialWindow(this.isSyncSocialWindow())
            .socialDataTimeFrameDays(Optional.ofNullable(this.getSocialDataTimeFrameDays()))
            .fetchEndDate(Optional.ofNullable(this.getFetchEndDate()).filter(s -> !s.isEmpty()));

    if (!paths.isEmpty()) {
      builder.applicationPaths(paths);
    } else {
      String resolvedName = applicationName != null ? applicationName.trim() : "";
      if (resolvedName.isEmpty()) {
        resolvedName =
            AnalysisConfig.deriveRepositoryName(Optional.ofNullable(repoPath), Optional.empty());
      }
      builder.applicationName(resolvedName).applicationRoot(Optional.ofNullable(applicationRoot));
    }
    return builder.build();
  }
}
