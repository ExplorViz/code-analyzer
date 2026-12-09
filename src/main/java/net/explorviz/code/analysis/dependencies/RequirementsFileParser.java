package net.explorviz.code.analysis.dependencies;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.explorviz.code.proto.DependencyData;


/** 
 * Extracts the dependencies declared in pip requirements files such as {@code requirements.txt} and
 * marks those that are known AI libraries. 
 */
public final class RequirementsFileParser {

  private static final char BYTE_ORDER_MARK = 0xFEFF;

  private static final String NAME = "[A-Za-z0-9](?:[A-Za-z0-9._-]*[A-Za-z0-9])?";
  private static final String CLAUSE = "(?:~=|===|==|!=|<=|>=|<|>)\\s*[A-Za-z0-9.*+!_-]+";

  private static final Pattern COMMENT = Pattern.compile("(?:^|\\s+)#.*$");
  private static final Pattern COMMENT_LINE = Pattern.compile("^\\s*#");
  private static final Pattern REQUIREMENT_OPTIONS = Pattern.compile("\\s+--?[A-Za-z].*$");
  private static final Pattern EDITABLE = Pattern.compile("^(?:-e|--editable)(?:\\s+|=)(.+)$");
  private static final Pattern URL_MARKER = Pattern.compile("\\s;");
  private static final Pattern NAME_AND_EXTRAS =
      Pattern.compile("^(" + NAME + ")\\s*(?:\\[([^\\]]*)\\])?\\s*(.*)$");
  private static final Pattern VERSION_SPECIFIER =
      Pattern.compile("^\\(?\\s*" + CLAUSE + "(?:\\s*,\\s*" + CLAUSE + ")*\\s*\\)?$");
  private static final Pattern VERSION_SPECIFIER_NOISE = Pattern.compile("[\\s()]");
  private static final Pattern URL_OR_PATH =
      Pattern.compile("^(?:[A-Za-z][A-Za-z0-9+.-]*://|file:|\\.{0,2}/|[A-Za-z]:\\\\).*");
  private static final Pattern EGG_FRAGMENT = Pattern.compile("[#&]egg=(" + NAME + ")");
  private static final Pattern WHEEL_FILE =
      Pattern.compile("(?:^|[/\\\\])([A-Za-z0-9][A-Za-z0-9_.]*)-[^/\\\\]*\\.whl$");

  private RequirementsFileParser() {}

  /**
   * Decides whether a file is a pip requirements file, e.g. {@code requirements.txt}, {@code
   * requirements-dev.txt}, {@code dev-requirements.in} or {@code requirements/base.txt}.
   *
   * @param path the file path, relative to the repository root
   * @return true if the file is treated as requirements file
   */
  public static boolean isRequirementsFile(final String path) {
    if (path == null) {
      return false;
    }
    final String normalized = path.replace('\\', '/').toLowerCase(Locale.ROOT);
    final int separator = normalized.lastIndexOf('/');
    final String fileName = normalized.substring(separator + 1);
    if (!fileName.endsWith(".txt") && !fileName.endsWith(".in")) {
      return false;
    }
    if (fileName.contains("requirements")) {
      return true;
    }
    if (separator <= 0) {
      return false;
    }
    final String directory =
        normalized.substring(normalized.lastIndexOf('/', separator - 1) + 1, separator);
    return "requirements".equals(directory);
  }

  /**
   * Parses the content of a requirements file.
   *
   * @param content the file content
   * @return the declared dependencies in file order, with the AI library set for known AI packages
   */
  public static List<DependencyData> parse(final String content) {
    final List<DependencyData> dependencies = new ArrayList<>();
    if (content == null || content.isEmpty()) {
      return dependencies;
    }

    final List<String> lines = Arrays.asList(content.split("\\R", -1));
    if (!lines.isEmpty() && !lines.get(0).isEmpty() && lines.get(0).charAt(0) == BYTE_ORDER_MARK) {
      lines.set(0, lines.get(0).substring(1));
    }

    final StringBuilder logicalLine = new StringBuilder();
    int startLine = 1;
    for (int index = 0; index < lines.size(); index++) {
      final String line = lines.get(index);
      if (logicalLine.isEmpty()) {
        startLine = index + 1;
      }
      final String trimmed = line.stripTrailing();
      if (trimmed.endsWith("\\") && !COMMENT_LINE.matcher(line).find()) {
        logicalLine.append(trimmed, 0, trimmed.length() - 1).append(' ');
        continue;
      }
      logicalLine.append(line);
      parseLine(logicalLine.toString(), startLine).ifPresent(dependencies::add);
      logicalLine.setLength(0);
    }
    if (!logicalLine.isEmpty()) {
      parseLine(logicalLine.toString(), startLine).ifPresent(dependencies::add);
    }
    return dependencies;
  }

  private static Optional<DependencyData> parseLine(final String line, final int lineNumber) {
    final String text = COMMENT.matcher(line).replaceFirst("").strip();
    if (text.isEmpty()) {
      return Optional.empty();
    }
    if (text.charAt(0) == '-') {
      return parseOption(text, lineNumber);
    }
    final String requirement = REQUIREMENT_OPTIONS.matcher(text).replaceFirst("").strip();
    if (isUrlOrPath(requirement)) {
      return parseUrlOrPath(requirement, lineNumber);
    }
    return parseRequirement(requirement, lineNumber);
  }

  /** Only editable installs declare a package, and only if their name is known. */
  private static Optional<DependencyData> parseOption(final String text, final int lineNumber) {
    final Matcher editable = EDITABLE.matcher(text);
    if (!editable.matches()) {
      return Optional.empty();
    }
    return parseUrlOrPath(editable.group(1).strip(), lineNumber);
  }

  /** Archives without a scheme are paths too, unless they are the URL of a direct reference. */
  private static boolean isUrlOrPath(final String requirement) {
    if (URL_OR_PATH.matcher(requirement).matches()) {
      return true;
    }
    final String lower = requirement.toLowerCase(Locale.ROOT);
    return requirement.indexOf('@') < 0
        && (lower.endsWith(".whl") || lower.endsWith(".zip") || lower.endsWith(".tar.gz"));
  }

  private static Optional<DependencyData> parseUrlOrPath(
      final String requirement, final int lineNumber) {
    final Matcher markerSeparator = URL_MARKER.matcher(requirement);
    String location = requirement;
    String marker = "";
    if (markerSeparator.find()) {
      location = requirement.substring(0, markerSeparator.start()).strip();
      marker = requirement.substring(markerSeparator.end()).strip();
    }

    final Matcher egg = EGG_FRAGMENT.matcher(location);
    if (egg.find()) {
      return Optional.of(dependency(egg.group(1), "", List.of(), marker, lineNumber));
    }
    final Matcher wheel = WHEEL_FILE.matcher(location);
    if (wheel.find()) {
      return Optional.of(dependency(wheel.group(1), "", List.of(), marker, lineNumber));
    }
    return Optional.empty();
  }

  private static Optional<DependencyData> parseRequirement(
      final String requirement, final int lineNumber) {
    final int markerStart = requirement.indexOf(';');
    final int urlStart = requirement.indexOf('@');
    final boolean directReference = urlStart >= 0 && (markerStart < 0 || urlStart < markerStart);

    final String head;
    String marker = "";
    if (directReference) {
      head = requirement.substring(0, urlStart);
      final String url = requirement.substring(urlStart + 1);
      final Matcher markerSeparator = URL_MARKER.matcher(url);
      if (markerSeparator.find()) {
        marker = url.substring(markerSeparator.end()).strip();
      }
    } else if (markerStart >= 0) {
      head = requirement.substring(0, markerStart);
      marker = requirement.substring(markerStart + 1).strip();
    } else {
      head = requirement;
    }

    final Matcher nameAndExtras = NAME_AND_EXTRAS.matcher(head.strip());
    if (!nameAndExtras.matches()) {
      return Optional.empty();
    }
    final String versionSpecifier = nameAndExtras.group(3).strip();
    if (!versionSpecifier.isEmpty()
        && (directReference || !VERSION_SPECIFIER.matcher(versionSpecifier).matches())) {
      return Optional.empty();
    }

    return Optional.of(
        dependency(
            nameAndExtras.group(1),
            VERSION_SPECIFIER_NOISE.matcher(versionSpecifier).replaceAll(""),
            extras(nameAndExtras.group(2)),
            marker,
            lineNumber));
  }

  private static List<String> extras(final String extras) {
    if (extras == null) {
      return List.of();
    }
    return Arrays.stream(extras.split(","))
        .map(String::strip)
        .filter(extra -> !extra.isEmpty())
        .toList();
  }

  private static DependencyData dependency(
      final String name,
      final String versionSpecifier,
      final List<String> extras,
      final String marker,
      final int lineNumber) {
    final DependencyData.Builder dependency =
        DependencyData.newBuilder()
            .setName(AiDependencyCatalog.normalizeName(name))
            .setVersionSpecifier(versionSpecifier)
            .addAllExtras(extras)
            .setMarker(marker)
            .setLine(lineNumber);
    AiDependencyCatalog.classify(name).ifPresent(dependency::setAiLibrary);
    return dependency.build();
  }
}
