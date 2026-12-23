package net.explorviz.code.analysis.dependencies;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import net.explorviz.code.proto.AiCategory;

/**
 * Translates the topics and keywords of a PyPI package into {@link AiCategory AI categories}.
 * Keywords are free text, so only terms that clearly describe a category are considered.
 */
public final class PypiCategoryMapper {

  private static final String AI_TOPIC = "Scientific/Engineering :: Artificial Intelligence";

  private static final Pattern AI_TERMS =
      terms(
          "llms?",
          "large language models?",
          "generative ai",
          "genai",
          "artificial intelligence",
          "machine learning",
          "deep learning",
          "neural networks?",
          "mcp",
          "model context protocol",
          "vector (?:database|db|store)s?");

  private static final Map<AiCategory, Pattern> CATEGORY_TERMS = new EnumMap<>(AiCategory.class);

  static {
    CATEGORY_TERMS.put(
        AiCategory.LLM_FRAMEWORK, terms("agents?", "agentic", "multi agents?", "llm framework"));
    CATEGORY_TERMS.put(
        AiCategory.MODEL_LIBRARY,
        terms("pretrained models?", "model hub", "language models?", "sentence embeddings?"));
    CATEGORY_TERMS.put(
        AiCategory.INFERENCE_RUNTIME, terms("inference", "model serving", "llm serving"));
    CATEGORY_TERMS.put(
        AiCategory.VECTOR_STORE,
        terms(
            "vector (?:database|db|store|search)s?",
            "similarity search",
            "nearest neighbou?rs?(?: search)?"));
    CATEGORY_TERMS.put(AiCategory.MCP, terms("mcp", "model context protocol"));
    CATEGORY_TERMS.put(
        AiCategory.AI_OPERATIONS,
        terms(
            "llm observability",
            "llm evaluation",
            "llm as a judge",
            "llmops",
            "mlops",
            "experiment tracking",
            "prompt management"));
  }

  private PypiCategoryMapper() {}

  /**
   * Decides whether a package presents itself as AI-related on PyPI.
   *
   * @param metadata the PyPI metadata of the package
   * @return true if its topics or keywords name AI
   */
  public static boolean isAiRelated(final PypiMetadata metadata) {
    return metadata.topics().stream().anyMatch(topic -> topic.startsWith(AI_TOPIC))
        || AI_TERMS.matcher(normalizeKeywords(metadata.keywords())).find();
  }

  /**
   * Determines the categories named by the keywords of an AI package. Must only be used for
   * packages that are known to be AI-related, since some terms have other meanings elsewhere.
   *
   * @param metadata the PyPI metadata of the package
   * @return the matching categories, empty if the keywords name none
   */
  public static Set<AiCategory> categories(final PypiMetadata metadata) {
    final String keywords = normalizeKeywords(metadata.keywords());
    final Set<AiCategory> categories = EnumSet.noneOf(AiCategory.class);
    CATEGORY_TERMS.forEach(
        (category, terms) -> {
          if (terms.matcher(keywords).find()) {
            categories.add(category);
          }
        });
    return categories;
  }

  /** Keywords are separated by commas or just by spaces, and may use hyphens within a term. */
  private static String normalizeKeywords(final String keywords) {
    return keywords.toLowerCase(Locale.ROOT).replaceAll("[\\s_-]+", " ");
  }

  /** Matches any of the given terms, but not as a part of a longer word. */
  private static Pattern terms(final String... terms) {
    return Pattern.compile(
        "(?<![\\p{L}\\p{N}])(?:" + String.join("|", terms) + ")(?![\\p{L}\\p{N}])");
  }
}
