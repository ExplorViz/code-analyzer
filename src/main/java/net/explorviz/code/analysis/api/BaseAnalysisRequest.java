package net.explorviz.code.analysis.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import jakarta.ws.rs.core.MediaType;
import java.util.List;
import net.explorviz.code.analysis.service.AnalysisConfig;
import org.jboss.resteasy.reactive.PartType;
import org.jboss.resteasy.reactive.RestForm;

public abstract class BaseAnalysisRequest {

  /** Optional multi-application configuration (name and repo-relative root per app). */
  public static final class ApplicationSpec {
    private String name;
    private String root;

    public String getName() {
      return name;
    }

    public void setName(final String name) {
      this.name = name;
    }

    public String getRoot() {
      return root;
    }

    public void setRoot(final String root) {
      this.root = root;
    }
  }

  private boolean sendToRemote = true;

  /** Repository configurations. * */
  @RestForm("repoRemoteUrl")
  private String repoRemoteUrl;

  @RestForm("repoPath")
  private String repoPath;

  @RestForm("branch")
  private String branch;

  @RestForm("startCommit")
  private String startCommit;

  @RestForm("endCommit")
  private String endCommit;

  @RestForm("commitAnalysisLimit")
  private Integer commitAnalysisLimit;

  @RestForm("maxLocForFullAnalysis")
  private Integer maxLocForFullAnalysis;

  @RestForm("firstParentCommitsOnly")
  private boolean firstParentCommitsOnly = true;

  @RestForm("skipCommitsWithoutRelevantFileChanges")
  private boolean skipCommitsWithoutRelevantFileChanges = false;

  /** Filter configurations. * */
  @RestForm("includeInAnalysisExpressions")
  private String includeInAnalysisExpressions;

  @RestForm("excludeFromAnalysisExpressions")
  private String excludeFromAnalysisExpressions;

  @RestForm("commitSamplingInterval")
  private Integer commitSamplingInterval;

  @RestForm("commitSamplingPeriod")
  private String commitSamplingPeriod;

  /** Analysis configurations. * */
  @RestForm("includeDataStructures")
  private boolean includeDataStructures = true;

  @RestForm("landscapeToken")
  private String landscapeToken = "mytokenvalue";

  @RestForm("applicationName")
  private String applicationName = "";

  @RestForm("applicationRoot")
  private String applicationRoot;

  @RestForm("applications")
  @PartType(MediaType.APPLICATION_JSON)
  private List<ApplicationSpec> applications;

  @RestForm("fetchSocialData")
  private boolean fetchSocialData = false;

  @RestForm("syncSocialWindow")
  private boolean syncSocialWindow = true;

  @RestForm("fetchEndDate")
  private String fetchEndDate;

  @RestForm("socialDataTimeFrameDays")
  private Integer socialDataTimeFrameDays;

  protected BaseAnalysisRequest() {}

  public String getRepoRemoteUrl() {
    return repoRemoteUrl;
  }

  public void setRepoRemoteUrl(final String repoRemoteUrl) {
    this.repoRemoteUrl = repoRemoteUrl;
  }

  public boolean isSendToRemote() {
    return sendToRemote;
  }

  public void setSendToRemote(final boolean sendToRemote) {
    this.sendToRemote = sendToRemote;
  }

  public String getRepoPath() {
    return repoPath;
  }

  public void setRepoPath(final String repoPath) {
    this.repoPath = repoPath;
  }

  public String getBranch() {
    return branch;
  }

  public void setBranch(final String branch) {
    this.branch = branch;
  }

  public String getIncludeInAnalysisExpressions() {
    return includeInAnalysisExpressions;
  }

  public void setIncludeInAnalysisExpressions(final String includeInAnalysisExpressions) {
    this.includeInAnalysisExpressions = includeInAnalysisExpressions;
  }

  public String getExcludeFromAnalysisExpressions() {
    return excludeFromAnalysisExpressions;
  }

  public void setExcludeFromAnalysisExpressions(final String excludeFromAnalysisExpressions) {
    this.excludeFromAnalysisExpressions = excludeFromAnalysisExpressions;
  }

  public String getApplicationRoot() {
    return applicationRoot;
  }

  public void setApplicationRoot(final String applicationRoot) {
    this.applicationRoot = applicationRoot;
  }

  public boolean isIncludeDataStructures() {
    return includeDataStructures;
  }

  public void setIncludeDataStructures(final boolean includeDataStructures) {
    this.includeDataStructures = includeDataStructures;
  }

  public String getStartCommit() {
    return startCommit;
  }

  public void setStartCommit(final String startCommit) {
    this.startCommit = startCommit;
  }

  public String getEndCommit() {
    return endCommit;
  }

  public void setEndCommit(final String endCommit) {
    this.endCommit = endCommit;
  }

  public String getLandscapeToken() {
    return landscapeToken;
  }

  public void setLandscapeToken(final String landscapeToken) {
    this.landscapeToken = landscapeToken;
  }

  public String getApplicationName() {
    return applicationName;
  }

  public void setApplicationName(final String applicationName) {
    this.applicationName = applicationName;
  }

  public List<ApplicationSpec> getApplications() {
    return applications;
  }

  public void setApplications(final List<ApplicationSpec> applications) {
    this.applications = applications;
  }

  public Integer getCommitAnalysisLimit() {
    return commitAnalysisLimit;
  }

  public void setCommitAnalysisLimit(final Integer commitAnalysisLimit) {
    this.commitAnalysisLimit = commitAnalysisLimit;
  }

  public Integer getCommitSamplingInterval() {
    return commitSamplingInterval;
  }

  public void setCommitSamplingInterval(final Integer commitSamplingInterval) {
    this.commitSamplingInterval = commitSamplingInterval;
  }

  public String getCommitSamplingPeriod() {
    return commitSamplingPeriod;
  }

  public void setCommitSamplingPeriod(final String commitSamplingPeriod) {
    this.commitSamplingPeriod = commitSamplingPeriod;
  }

  public Integer getMaxLocForFullAnalysis() {
    return maxLocForFullAnalysis;
  }

  public void setMaxLocForFullAnalysis(final Integer maxLocForFullAnalysis) {
    this.maxLocForFullAnalysis = maxLocForFullAnalysis;
  }

  public boolean isFirstParentCommitsOnly() {
    return firstParentCommitsOnly;
  }

  public void setFirstParentCommitsOnly(final boolean firstParentCommitsOnly) {
    this.firstParentCommitsOnly = firstParentCommitsOnly;
  }

  public boolean isSkipCommitsWithoutRelevantFileChanges() {
    return skipCommitsWithoutRelevantFileChanges;
  }

  public void setSkipCommitsWithoutRelevantFileChanges(
      final boolean skipCommitsWithoutRelevantFileChanges) {
    this.skipCommitsWithoutRelevantFileChanges = skipCommitsWithoutRelevantFileChanges;
  }

  public boolean isFetchSocialData() {
    return fetchSocialData;
  }

  public void setFetchSocialData(final boolean fetchSocialData) {
    this.fetchSocialData = fetchSocialData;
  }

  public boolean isSyncSocialWindow() {
    return syncSocialWindow;
  }

  public void setSyncSocialWindow(final boolean syncSocialWindow) {
    this.syncSocialWindow = syncSocialWindow;
  }

  public String getFetchEndDate() {
    return fetchEndDate;
  }

  public void setFetchEndDate(final String fetchEndDate) {
    this.fetchEndDate = fetchEndDate;
  }

  public Integer getSocialDataTimeFrameDays() {
    return socialDataTimeFrameDays;
  }

  public void setSocialDataTimeFrameDays(final Integer socialDataTimeFrameDays) {
    this.socialDataTimeFrameDays = socialDataTimeFrameDays;
  }

  public abstract AnalysisConfig toConfig() throws JsonProcessingException;
}
