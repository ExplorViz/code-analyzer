package net.explorviz.code.analysis.service;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;


public class RepoTreeValidator {

  public record ValidatedTree(
      String repoName,
      Path repoPath,
      List<Path> appDirs) {}

  private RepoTreeValidator() {}

  public static ValidatedTree validate(Path inputPath) throws IOException {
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
