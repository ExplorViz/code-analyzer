package net.explorviz.code.analysis.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import net.explorviz.code.analysis.export.GrpcExporter;
import net.explorviz.code.proto.CommitData;
import net.explorviz.code.proto.FileData;
import net.explorviz.code.proto.StateData;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

@ApplicationScoped
public class JsonImportService {

  private static final Logger LOGGER = LoggerFactory.getLogger(JsonImportService.class);

  @ConfigProperty(name = "explorviz.gitanalysis.run-mode", defaultValue = "api")
  /* default */ String runModeProperty;

  @Inject /* default */ GrpcExporter grpcExporter;
  @Inject ObjectMapper objectMapper;
  @Inject /* default */ JsonToProtoConverter jsonToProtoConverter;

  public record ValidatedTree(
      String repoName,
      Path repoPath,
      List<Path> appDirs) {}

  public record CommitReportContent(
      Path filePath,
      int index,
      String rawJson,
      byte[] rawBytes
  ) {
    public JsonNode asJsonTree(ObjectMapper mapper) throws IOException {
      return mapper.readTree(rawBytes);
    }
  }

  public void persistFromLocalPath(final String localPath)
      throws IOException {
    ValidatedTree tree = validateJsonExportStructure(Path.of(localPath));

    final String branchName = getRootFieldFromJson("branchName", tree.appDirs().getFirst())
        .orElseThrow(() -> new IllegalArgumentException("No branch name in file"));
    final String landscapeToken = getRootFieldFromJson("landscapeToken", tree.appDirs().getFirst())
        .orElseThrow(() -> new IllegalArgumentException("No landscape token in file"));
    final Map<String, String> applicationPathsMap = new LinkedHashMap<>();
    if (tree.appDirs().size() == 1) {
      applicationPathsMap.put(tree.repoName(), tree.repoName());
    } else {
      for (final Path appDir : tree.appDirs()) {
        applicationPathsMap.put(appDir.getFileName().toString(), tree.repoName());
      }
    }

    final boolean ciMode = !"api".equals(runModeProperty);
    final StateData remoteState =
        grpcExporter.getStateData(
            tree.repoName(),
            branchName,
            landscapeToken,
            applicationPathsMap,
            "",
            !ciMode);

    remoteState.getCommitId();
    final boolean landscapeHasPersistedCommits =
        !remoteState.getCommitId().isBlank();

    for (final Path appDir : tree.appDirs()) {
      int nextCommitFileIndex;
      if (landscapeHasPersistedCommits) {
        nextCommitFileIndex = findIndex(appDir, remoteState.getCommitId()).orElse(-1) + 1;
      } else {
        nextCommitFileIndex = 0;
      }

      while (true) {
        CommitReportContent commitReport = loadCommitReportByIndex(appDir, nextCommitFileIndex)
            .orElse(null);
        if (commitReport == null) {
          break;
        }

        JsonNode json = commitReport.asJsonTree(objectMapper);
        CommitData commitData = jsonToProtoConverter.toCommitData(
            json,
            landscapeToken,
            tree.repoName(),
            branchName
        );
        grpcExporter.persistCommit(commitData);

        List<FileData> commitFileData = jsonToProtoConverter.loadFileDataForCommit(
            appDir,
            json,
            landscapeToken,
            tree.repoName()
        );

        grpcExporter.persistFilesBatch(commitFileData);

        nextCommitFileIndex += 1;
      }
    }
  }

  public void persistFromUpload(final Path zipPath) throws IOException {
    final Path tempDir = Files.createTempDirectory("explorviz-json-import-");
    try {
      final String topLevelDir = extractZipToDirectory(zipPath, tempDir);
      final String repoPath = tempDir.resolve(topLevelDir).toString();

      persistFromLocalPath(repoPath);
    } finally {
      deleteDirectoryQuietly(tempDir);
    }
  }

  private Optional<String> getRootFieldFromJson(
      final String fieldName,
      final Path appDir
  ) throws IOException {
    if (!Files.isDirectory(appDir)) {
      throw new IllegalArgumentException("Not a directory: " + appDir);
    }

    Optional<Path> firstJson;
    try (Stream<Path> entries = Files.list(appDir)) {
      firstJson = entries
          .filter(Files::isRegularFile)
          .filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".json"))
          .filter(p -> p.getFileName().toString().startsWith("CommitReport_"))
          .findFirst();
    }

    if (firstJson.isEmpty()) {
      return Optional.empty();
    }

    JsonNode root = objectMapper.readTree(firstJson.get().toFile());
    JsonNode fieldNode = root.get(fieldName);
    if (fieldNode == null || !fieldNode.isTextual()) {
      throw new IllegalArgumentException("Missing or non-text '" + fieldName + "' in " + firstJson.get());
    }

    return Optional.of(fieldNode.asText());
  }

  private OptionalInt findIndex(Path appDir, String commitId) throws IOException {
    final Pattern indexPattern = Pattern.compile("_(\\d+)\\.json$");

    Objects.requireNonNull(appDir, "appDir must not be null");
    Objects.requireNonNull(commitId, "commitId must not be null");

    if (!Files.isDirectory(appDir)) {
      throw new IllegalArgumentException("Not a directory: " + appDir);
    }

    String expectedPrefix = "CommitReport_" + commitId + "_";

    try (Stream<Path> entries = Files.list(appDir)) {
      return entries
          .filter(Files::isRegularFile)
          .map(p -> p.getFileName().toString())
          .filter(name -> name.startsWith(expectedPrefix) && name.endsWith(".json"))
          .map(name -> name.substring(expectedPrefix.length() - 1))
          .map(indexPattern::matcher)
          .filter(Matcher::matches)
          .mapToInt(m -> Integer.parseInt(m.group(1)))
          .findFirst();
    }
  }

  private Optional<CommitReportContent> loadCommitReportByIndex(
      Path appDir,
      int index)
  throws IOException {
    Objects.requireNonNull(appDir, "appDir must not be null");
    if (index < 0) {
      throw new IllegalArgumentException("Index must not be negative: " + index);
    }
    if (!Files.isDirectory(appDir)) {
      throw new IllegalArgumentException("Not a directory: " + appDir);
    }

    Pattern exactIndexPattern = Pattern.compile(
        "^" + Pattern.quote("CommitReport_") + ".+_" + index + "\\.json$"
    );

    Optional<Path> match;
    try (Stream<Path> entries = Files.list(appDir)) {
      match = entries
          .filter(Files::isRegularFile)
          .filter(p -> exactIndexPattern.matcher(p.getFileName().toString()).matches())
          .findFirst();
    }

    if (match.isEmpty()) {
      return Optional.empty();
    }

    Path file = match.get();
    byte[] bytes = Files.readAllBytes(file);
    String content = new String(bytes, StandardCharsets.UTF_8);
    return Optional.of(new CommitReportContent(file, index, content, bytes));
  }

  private static String extractZipToDirectory(final Path zipPath, final Path targetRoot) throws IOException {
    final Path normalizedRoot = targetRoot.toAbsolutePath().normalize();
    String expectedTopLevel = null;

    try (InputStream fileIn = Files.newInputStream(zipPath);
        ZipInputStream zipIn = new ZipInputStream(fileIn, StandardCharsets.UTF_8)) {
      ZipEntry entry;
      while ((entry = zipIn.getNextEntry()) != null) {
        final String normalizedEntryName = entry.getName().replace('\\', '/').replaceAll("^/+", "");
        if (normalizedEntryName.isBlank()) {
          zipIn.closeEntry();
          continue;
        }

        final Path resolvedTarget = resolveSafeEntryPath(normalizedRoot, normalizedEntryName);

        if (entry.isDirectory()) {
          Files.createDirectories(resolvedTarget);
        } else {
          final String[] parts = normalizedEntryName.split("/");
          if (parts.length < 3) {
            throw new IllegalArgumentException(
                "Zip entry must be at least '<repo-level>/<app-level>/<file.json>', got: "
                  + entry.getName());
          }

          final String topLevel = parts[0];
          if (expectedTopLevel == null) {
            expectedTopLevel = topLevel;
          } else if (!expectedTopLevel.equals(topLevel)) {
            throw new IllegalArgumentException(
                "All zip entries must share top-level directory '"
                    + expectedTopLevel
                    + "', found '"
                    + topLevel
                    + "' in: "
                    + entry.getName());
          }

          final Path parent = resolvedTarget.getParent();
          if (parent != null) {
            Files.createDirectories(parent);
          }
          Files.copy(zipIn, resolvedTarget);
        }

        zipIn.closeEntry();
      }
    }

    if (expectedTopLevel == null) {
      throw new IllegalArgumentException("ZIP archive contained no files.");
    }
    return expectedTopLevel;
  }

  private static Path resolveSafeEntryPath(final Path normalizedRoot, final String entryName) {
    final Path candidate;
    try {
      candidate = normalizedRoot.resolve(entryName).normalize();
    } catch (InvalidPathException e) {
      throw new IllegalArgumentException("Invalid zip entry path: " + entryName, e);
    }

    if (!candidate.startsWith(normalizedRoot) || candidate.equals(normalizedRoot)) {
      throw new IllegalArgumentException("Unsafe zip entry path: " + entryName);
    }
    return candidate;
  }

  private static void deleteDirectoryQuietly(final Path root) {
    if (root == null || !Files.exists(root)) {
      return;
    }
    try (Stream<Path> walk = Files.walk(root)) {
      walk.sorted(Comparator.reverseOrder())
          .forEach(
              path -> {
                try {
                  Files.deleteIfExists(path);
                } catch (IOException ignored) {
                  // Best-effort cleanup of temp dir
                }
              });
    } catch (IOException ignored) {
      // Best-effort cleanup of temp dir
    }
  }

  private static ValidatedTree validateJsonExportStructure(Path inputPath) throws IOException {
    if (inputPath == null) {
      throw new IllegalArgumentException("Path must not be null");
    }

    Path normalized = inputPath.normalize();
    if (!Files.isDirectory(normalized)) {
      throw new IllegalArgumentException("Path is not an existing directory: " + normalized);
    }

    Path fileName = normalized.getFileName();
    if (fileName == null) {
      throw new IllegalArgumentException("Cannot determine repo name from: " + normalized);
    }
    String repoName = fileName.toString();

    List<Path> appDirs;
    try (Stream<Path> children = Files.list(normalized)) {
      List<Path> entries = children.toList();
      if (entries.isEmpty()) {
        throw new IllegalArgumentException("Repo directory '" + repoName + "' must contain at least one app directory");
      }
      for (Path entry : entries) {
        if (!Files.isDirectory(entry)) {
          throw new IllegalArgumentException(
              "Repo directory '" + repoName + "' contains non-directory entry: "
                  + entry.getFileName()
          );
        }
      }
      appDirs = entries;
    }

    for (Path appDir : appDirs) {
      validateAppSubtree(appDir);
    }

    return new ValidatedTree(repoName, normalized, appDirs);
  }

  private static void validateAppSubtree(Path appDir) throws IOException {
    try (Stream<Path> walk = Files.walk(appDir)) {
      walk.forEach(p -> {
        if (Files.isRegularFile(p)) {
          String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
          if (!name.endsWith(".json")) {
            throw new IllegalArgumentException(
                "Only .json files are allowed under '"
                    + appDir.getFileName()
                    + "', found: " + p
            );
          }
        } else if (!Files.isDirectory(p)) {
          throw new IllegalArgumentException("Unsupported entry type in tree: " + p);
        }
      });
    } catch (UncheckedIOException e) {
      throw e.getCause();
    }
  }
}
