package net.explorviz.code.analysis.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.google.protobuf.Timestamp;
import net.explorviz.code.proto.CommitData;
import net.explorviz.code.proto.ContributorData;
import net.explorviz.code.proto.FileIdentifier;
import net.explorviz.code.proto.FileRename;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class JsonCommitDataMapper {

  private JsonCommitDataMapper() {}

  public static CommitData toCommitData(
      JsonNode json,
      String fallbackLandscapeToken,
      String fallbackRepoName,
      String fallbackBranchName
  ) {
    Objects.requireNonNull(json, "json must not be null");

    String landscapeToken = firstNonBlank(textOrNull(json, "landscapeToken"), fallbackLandscapeToken);
    String repoName = firstNonBlank(textOrNull(json, "repositoryName"), fallbackRepoName);
    String branchName = firstNonBlank(textOrNull(json, "branchName"), fallbackBranchName);

    CommitData.Builder builder = CommitData.newBuilder()
        .setLandscapeToken(nullToEmpty(landscapeToken))
        .setRepositoryName(nullToEmpty(repoName))
        .setCommitId(firstNonBlank(textOrNull(json, "commitId"), ""))
        .setParentCommitId(firstNonBlank(textOrNull(json, "parentCommitId"), ""))
        .setBranchName(nullToEmpty(branchName));

    Timestamp authorDate = toTimestamp(json.path("authorDate"));
    if (authorDate != null) {
      builder.setAuthorDate(authorDate);
    }

    Timestamp commitDate = toTimestamp(json.path("commitDate"));
    if (commitDate != null) {
      builder.setCommitDate(commitDate);
    }

    JsonNode authorNode = json.path("author");
    if (authorNode.isObject()) {
      builder.setAuthor(toContributorData(authorNode));
    }

    builder.addAllTags(readStringList(json, "tags"));
    builder.addAllParentCommitIds(readStringList(json, "parentCommitIds"));

    builder.addAllAddedFiles(readFileIdentifiers(json, "addedFiles"));
    builder.addAllModifiedFiles(readFileIdentifiers(json, "modifiedFiles"));
    builder.addAllDeletedFiles(readFileIdentifiers(json, "deletedFiles"));
    builder.addAllUnchangedFiles(readFileIdentifiers(json, "unchangedFiles"));
    builder.addAllRenamedFiles(readFileRenames(json, "renamedFiles"));

    int analysisFileCount =
        json.has("analysisFileCount") && json.path("analysisFileCount").canConvertToInt()
          ? json.path("analysisFileCount").asInt()
          : builder.getAddedFilesCount() + builder.getModifiedFilesCount() + builder.getUnchangedFilesCount();
    builder.setAnalysisFileCount(analysisFileCount);

    return builder.build();
  }

  private static ContributorData toContributorData(JsonNode node) {
    return ContributorData.newBuilder()
        .setLandscapeToken(firstNonBlank(textOrNull(node, "landscapeToken"), ""))
        .setRepositoryName(firstNonBlank(textOrNull(node, "repositoryName"), ""))
        .setGitUsername(firstNonBlank(textOrNull(node, "gitUsername"), ""))
        .setEmail(firstNonBlank(textOrNull(node, "email"), ""))
        .setContributorId(firstNonBlank(textOrNull(node, "contributorId"), ""))
        .setGithubLogin(firstNonBlank(textOrNull(node, "githubLogin"), ""))
        .setAvatarUrl(firstNonBlank(textOrNull(node, "avatarUrl"), ""))
        .build();
  }

  private static List<String> readStringList(JsonNode parent, String field) {
    JsonNode array = parent.path(field);
    if (!array.isArray()) {
      return List.of();
    }
    List<String> result = new ArrayList<>(array.size());
    for (JsonNode item : array) {
      if (item.isTextual() && !item.asText().isBlank()) {
        result.add(item.asText());
      }
    }
    return result;
  }

  private static List<FileIdentifier> readFileIdentifiers(JsonNode parent, String field) {
    JsonNode array = parent.path(field);
    if (!array.isArray()) {
      return List.of();
    }
    List<FileIdentifier> result = new ArrayList<>(array.size());
    for (JsonNode item : array) {
      if (item.isObject()) {
        result.add(toFileIdentifier(item));
      }
    }
    return result;
  }

  private static FileIdentifier toFileIdentifier(JsonNode node) {
    return FileIdentifier.newBuilder()
        .setFileHash(firstNonBlank(textOrNull(node, "fileHash"), ""))
        .setFilePath(firstNonBlank(textOrNull(node, "filePath"), ""))
        .build();
  }

  private static List<FileRename> readFileRenames(JsonNode parent, String field) {
    JsonNode array = parent.path(field);
    if (!array.isArray()) {
      return List.of();
    }
    List<FileRename> result = new ArrayList<>(array.size());
    for (JsonNode item : array) {
      if (!item.isObject()) {
        continue;
      }
      FileRename.Builder renameBuilder = FileRename.newBuilder()
          .setSimilarity(
              item.path("similarity").canConvertToInt()
                  ? item.path("similarity").asInt() :
                  0
          );

      JsonNode oldNode = item.path("oldFile");
      if (oldNode.isObject()) {
        renameBuilder.setOldFile(toFileIdentifier(oldNode));
      }

      JsonNode newNode = item.path("newFile");
      if (newNode.isObject()) {
        renameBuilder.setNewFile(toFileIdentifier(newNode));
      }

      result.add(renameBuilder.build());
    }
    return result;
  }

  private static Timestamp toTimestamp(JsonNode node) {
    if (node == null || node.isMissingNode() || node.isNull()) {
      return null;
    }
    if (node.isTextual()) {
      String raw = node.asText().trim();
      if (raw.isEmpty()) {
        return null;
      }
      try {
        Instant instant = Instant.parse(raw);
        return Timestamp.newBuilder()
            .setSeconds(instant.getEpochSecond())
            .setNanos(instant.getNano())
            .build();
      } catch (DateTimeParseException ignored) {
        return null;
      }
    }
    return null;
  }

  private static String textOrNull(JsonNode node, String field) {
    JsonNode value = node.path(field);
    return value.isTextual() ? value.asText() : null;
  }

  private static String firstNonBlank(String... candidates) {
    for (String candidate : candidates) {
      if (candidate != null && !candidate.isBlank()) {
        return candidate;
      }
    }
    return "";
  }

  private static String nullToEmpty(String value) {
    return value == null ? "" : value;
  }
}
