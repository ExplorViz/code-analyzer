package net.explorviz.code.analysis.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.protobuf.Timestamp;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import net.explorviz.code.proto.ClassData;
import net.explorviz.code.proto.ClassType;
import net.explorviz.code.proto.CommitData;
import net.explorviz.code.proto.ContributorData;
import net.explorviz.code.proto.FieldData;
import net.explorviz.code.proto.FileData;
import net.explorviz.code.proto.FileIdentifier;
import net.explorviz.code.proto.FileRename;
import net.explorviz.code.proto.FunctionData;
import net.explorviz.code.proto.Language;
import net.explorviz.code.proto.ParameterData;

@ApplicationScoped
public class JsonToProtoConverter {

  @Inject ObjectMapper objectMapper;

  private record FileRef(String filePath, String fileHash) {}

  public List<FileData> loadFileDataForCommit(
      Path appDir,
      JsonNode commitReportJson,
      String fallbackLandscapeToken,
      String fallbackRepoName)
      throws IOException {
    Objects.requireNonNull(appDir, "appDir must not be null");
    Objects.requireNonNull(commitReportJson, "commitReportJson must not be null");

    Path normalizedAppDir = appDir.toAbsolutePath().normalize();
    if (!Files.isDirectory(normalizedAppDir)) {
      throw new IllegalArgumentException("App directory does not exists: " + normalizedAppDir);
    }

    List<FileRef> commitFiles = extractCommitFiles(commitReportJson);
    List<FileData> result = new ArrayList<>(commitFiles.size());

    for (FileRef ref : commitFiles) {
      Optional<Path> jsonFile = resolveFileJson(normalizedAppDir, ref);
      if (jsonFile.isEmpty()) {
        continue;
      }
      JsonNode fileNode = objectMapper.readTree(jsonFile.get().toFile());
      result.add(toFileData(fileNode, ref, fallbackLandscapeToken, fallbackRepoName));
    }

    return result;
  }

  private static List<FileRef> extractCommitFiles(JsonNode report) {
    Map<String, FileRef> unique = new LinkedHashMap<>();

    for (String listField : List.of("addedFiles", "modifiedFiles", "unchangedFiles")) {
      JsonNode array = report.path(listField);
      if (!array.isArray()) {
        continue;
      }
      for (JsonNode entry : array) {
        addFileRef(unique, entry);
      }
    }

    JsonNode renamedArray = report.path("renamedFiles");
    if (renamedArray.isArray()) {
      for (JsonNode renameEntry : renamedArray) {
        JsonNode newFile = renameEntry.path("newFile");
        if (newFile.isObject()) {
          addFileRef(unique, newFile);
        }
      }
    }

    return List.copyOf(unique.values());
  }

  private static void addFileRef(Map<String, FileRef> unique, JsonNode node) {
    if (!node.isObject()) {
      return;
    }
    String filePath = textOrEmpty(node, "filePath");
    String fileHash = textOrEmpty(node, "fileHash");
    if (filePath.isBlank() && fileHash.isBlank()) {
      return;
    }
    String key = filePath + "|" + fileHash;
    unique.putIfAbsent(key, new FileRef(filePath, fileHash));
  }

  private static Optional<Path> resolveFileJson(Path filesRoot, FileRef ref) throws IOException {
    if (!ref.filePath().isBlank() && !ref.fileHash().isBlank()) {
      Path direct = filesRoot.resolve(ref.filePath() + "_" + ref.fileHash() + ".json").normalize();
      if (direct.startsWith(filesRoot) && Files.isRegularFile(direct)) {
        return Optional.of(direct);
      }
    }

    if (ref.fileHash().isBlank()) {
      return Optional.empty();
    }

    String hashSuffix = "_" + ref.fileHash() + ".json";
    try (Stream<Path> walk = Files.walk(filesRoot)) {
      return walk.filter(Files::isRegularFile)
          .filter(p -> p.getFileName().toString().endsWith(hashSuffix))
          .findFirst();
    }
  }

  public CommitData toCommitData(
      JsonNode json,
      String fallbackLandscapeToken,
      String fallbackRepoName,
      String fallbackBranchName) {
    Objects.requireNonNull(json, "json must not be null");

    String landscapeToken =
        firstNonBlank(textOrNull(json, "landscapeToken"), fallbackLandscapeToken);
    String repoName = firstNonBlank(textOrNull(json, "repositoryName"), fallbackRepoName);
    String branchName = firstNonBlank(textOrNull(json, "branchName"), fallbackBranchName);

    CommitData.Builder builder =
        CommitData.newBuilder()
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
    builder.addAllRenamedFiles(readFileRenames(json));

    int analysisFileCount =
        json.has("analysisFileCount") && json.path("analysisFileCount").canConvertToInt()
            ? json.path("analysisFileCount").asInt()
            : builder.getAddedFilesCount()
                + builder.getModifiedFilesCount()
                + builder.getUnchangedFilesCount();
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

  private static FileIdentifier toFileIdentifier(JsonNode node) {
    return FileIdentifier.newBuilder()
        .setFileHash(firstNonBlank(textOrNull(node, "fileHash"), ""))
        .setFilePath(firstNonBlank(textOrNull(node, "filePath"), ""))
        .build();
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

  private static FileData toFileData(
      JsonNode json, FileRef ref, String fallbackLandscapeToken, String fallbackRepoName) {
    String landscapeToken =
        firstNonBlank(textOrNull(json, "landscapeToken"), fallbackLandscapeToken);
    String repoName = firstNonBlank(textOrNull(json, "repositoryName"), fallbackRepoName);
    String fileHash = firstNonBlank(textOrNull(json, "fileHash"), ref.fileHash());
    String filePath = firstNonBlank(textOrNull(json, "filePath"), ref.filePath());

    FileData.Builder builder =
        FileData.newBuilder()
            .setLandscapeToken(landscapeToken)
            .setRepositoryName(repoName)
            .setFileHash(fileHash)
            .setFilePath(filePath)
            .setLanguage(toLanguage(json.path("language")))
            .addAllImportNames(readStringList(json, "importNames"))
            .addAllClasses(readClassList(json, "classes"))
            .addAllFunctions(readFunctionList(json))
            .putAllMetrics(readMetrics(json))
            .setLastEditor(firstNonBlank(textOrNull(json, "lastEditor"), ""))
            .setAddedLines(intOrZero(json, "addedLines"))
            .setModifiedLines(intOrZero(json, "modifiedLines"))
            .setDeletedLines(intOrZero(json, "deletedLines"));

    String packageName = textOrNull(json, "packageName");
    if (packageName != null) {
      builder.setPackageName(packageName);
    }

    return builder.build();
  }

  private static ClassData toClassData(JsonNode node) {
    return ClassData.newBuilder()
        .setName(textOrEmpty(node, "name"))
        .setType(toClassType(node.path("type")))
        .addAllModifiers(readStringList(node, "modifiers"))
        .addAllImplementedInterfaces(readStringList(node, "implementedInterfaces"))
        .addAllSuperclasses(readStringList(node, "superclasses"))
        .addAllAnnotations(readStringList(node, "annotations"))
        .addAllFields(readFieldList(node))
        .addAllInnerClasses(readClassList(node, "innerClasses"))
        .addAllFunctions(readFunctionList(node))
        .addAllEnumValues(readStringList(node, "enumValues"))
        .putAllMetrics(readMetrics(node))
        .build();
  }

  private static FunctionData toFunctionData(JsonNode node) {
    return FunctionData.newBuilder()
        .setName(textOrEmpty(node, "name"))
        .setReturnType(firstNonBlank(textOrNull(node, "returnType"), ""))
        .setIsConstructor(boolOrFalse(node, "isConstructor"))
        .addAllAnnotations(readStringList(node, "annotations"))
        .addAllModifiers(readStringList(node, "modifiers"))
        .addAllParameters(readParameterList(node))
        .addAllOutgoingMethodCalls(readStringList(node, "outgoingMethodCalls"))
        .putAllMetrics(readMetrics(node))
        .setStartLine(intOrZero(node, "startLine"))
        .setEndLine(intOrZero(node, "endLine"))
        .build();
  }

  private static ParameterData toParameterData(JsonNode node) {
    return ParameterData.newBuilder()
        .setName(textOrEmpty(node, "name"))
        .setType(textOrEmpty(node, "type"))
        .addAllModifiers(readStringList(node, "modifiers"))
        .build();
  }

  private static FieldData toFieldData(JsonNode node) {
    return FieldData.newBuilder()
        .setName(textOrEmpty(node, "name"))
        .setType(textOrEmpty(node, "type"))
        .addAllModifiers(readStringList(node, "modifiers"))
        .build();
  }

  private static Language toLanguage(JsonNode node) {
    if (node == null || node.isMissingNode() || node.isNull()) {
      return Language.LANGUAGE_UNSPECIFIED;
    }
    if (node.isIntegralNumber()) {
      Language byNumber = Language.forNumber(node.asInt());
      return byNumber != null ? byNumber : Language.LANGUAGE_UNSPECIFIED;
    }
    if (node.isTextual()) {
      String normalized = node.asText().trim().toUpperCase(Locale.ROOT);
      switch (normalized) {
        case "C#", "C_SHARP" -> {
          return Language.CSHARP;
        }
        case "C++" -> {
          return Language.CPP;
        }
        case "JS" -> {
          return Language.JAVASCRIPT;
        }
        case "TS" -> {
          return Language.TYPESCRIPT;
        }
        default -> {
          try {
            return Language.valueOf(normalized);
          } catch (IllegalArgumentException ignored) {
            return Language.LANGUAGE_UNSPECIFIED;
          }
        }
      }
    }
    return Language.LANGUAGE_UNSPECIFIED;
  }

  private static ClassType toClassType(JsonNode node) {
    if (node == null || node.isMissingNode() || node.isNull()) {
      return ClassType.CLASS_TYPE_UNSPECIFIED;
    }
    if (node.isIntegralNumber()) {
      ClassType byNumber = ClassType.forNumber(node.asInt());
      return byNumber != null ? byNumber : ClassType.CLASS_TYPE_UNSPECIFIED;
    }
    if (node.isTextual()) {
      String normalized = node.asText().trim().toUpperCase(Locale.ROOT);
      try {
        return ClassType.valueOf(normalized);
      } catch (IllegalArgumentException ignored) {
        return ClassType.CLASS_TYPE_UNSPECIFIED;
      }
    }
    return ClassType.CLASS_TYPE_UNSPECIFIED;
  }

  private static List<FileRename> readFileRenames(JsonNode parent) {
    JsonNode array = parent.path("renamedFiles");
    if (!array.isArray()) {
      return List.of();
    }
    List<FileRename> result = new ArrayList<>(array.size());
    for (JsonNode item : array) {
      if (!item.isObject()) {
        continue;
      }
      FileRename.Builder renameBuilder =
          FileRename.newBuilder()
              .setSimilarity(
                  item.path("similarity").canConvertToInt() ? item.path("similarity").asInt() : 0);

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

  private static List<ClassData> readClassList(JsonNode parent, String field) {
    JsonNode array = parent.path(field);
    if (!array.isArray()) {
      return List.of();
    }
    List<ClassData> list = new ArrayList<>(array.size());
    for (JsonNode item : array) {
      if (item.isObject()) {
        list.add(toClassData(item));
      }
    }
    return list;
  }

  private static List<FunctionData> readFunctionList(JsonNode parent) {
    JsonNode array = parent.path("functions");
    if (!array.isArray()) {
      return List.of();
    }
    List<FunctionData> list = new java.util.ArrayList<>(array.size());
    for (JsonNode item : array) {
      if (item.isObject()) {
        list.add(toFunctionData(item));
      }
    }
    return list;
  }

  private static List<ParameterData> readParameterList(JsonNode parent) {
    JsonNode array = parent.path("parameters");
    if (!array.isArray()) {
      return List.of();
    }
    List<ParameterData> list = new java.util.ArrayList<>(array.size());
    for (JsonNode item : array) {
      if (item.isObject()) {
        list.add(toParameterData(item));
      }
    }
    return list;
  }

  private static List<FieldData> readFieldList(JsonNode parent) {
    JsonNode array = parent.path("fields");
    if (!array.isArray()) {
      return List.of();
    }
    List<FieldData> list = new java.util.ArrayList<>(array.size());
    for (JsonNode item : array) {
      if (item.isObject()) {
        list.add(toFieldData(item));
      }
    }
    return list;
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

  private static Map<String, Double> readMetrics(JsonNode parent) {
    JsonNode obj = parent.path("metrics");
    if (!obj.isObject()) {
      return Map.of();
    }
    Map<String, Double> map = new java.util.LinkedHashMap<>();
    for (var entry : obj.properties()) {
      if (entry.getValue().isNumber()) {
        map.put(entry.getKey(), entry.getValue().asDouble());
      }
    }
    return map;
  }

  private static int intOrZero(JsonNode node, String... fields) {
    for (String field : fields) {
      JsonNode value = node.path(field);
      if (value.canConvertToInt()) {
        return value.asInt();
      }
    }
    return 0;
  }

  private static boolean boolOrFalse(JsonNode node, String... fields) {
    for (String field : fields) {
      JsonNode value = node.path(field);
      if (value.isBoolean()) {
        return value.asBoolean();
      }
    }
    return false;
  }

  private static String textOrEmpty(JsonNode node, String field) {
    String val = textOrNull(node, field);
    return val != null ? val : "";
  }

  private static String textOrNull(JsonNode node, String field) {
    JsonNode value = node.path(field);
    return value.isTextual() ? value.asText() : null;
  }

  private static String firstNonBlank(String... values) {
    String found = firstNonBlankOrNull(values);
    return found != null ? found : "";
  }

  private static String firstNonBlankOrNull(String... values) {
    for (String v : values) {
      if (v != null && !v.isBlank()) {
        return v;
      }
    }
    return null;
  }

  private static String nullToEmpty(String value) {
    return value == null ? "" : value;
  }
}
