package net.explorviz.code.analysis.dependencies;

import java.util.List;

/**
 * The part of the PyPI metadata of a package that describes its purpose.
 *
 * @param name the package name as displayed on PyPI
 * @param topics the topic classifiers without the leading {@code Topic ::}, e.g. {@code
 *     Scientific/Engineering :: Artificial Intelligence}
 * @param keywords the free-text keywords as entered by the package maintainers
 */
public record PypiMetadata(String name, List<String> topics, String keywords) {

  public PypiMetadata {
    topics = List.copyOf(topics);
  }
}
