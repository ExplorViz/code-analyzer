package net.explorviz.code.analysis.dependencies;

import java.util.List;
import java.util.Set;
import net.explorviz.code.proto.AiCategory;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PypiCategoryMapperTest {

  @Test
  void recognizesAiPackagesByTopic() {
    Assertions.assertTrue(
        PypiCategoryMapper.isAiRelated(
            new PypiMetadata(
                "a", List.of("Scientific/Engineering :: Artificial Intelligence"), "")));
    Assertions.assertFalse(
        PypiCategoryMapper.isAiRelated(
            new PypiMetadata("a", List.of("Scientific/Engineering"), "")));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "pytorch, machine learning",
        "tensor machine-learning python",
        "LLM,tools",
        "sdk, vector database",
        "neural_networks"
      })
  void recognizesAiPackagesByKeyword(final String keywords) {
    Assertions.assertTrue(PypiCategoryMapper.isAiRelated(keywords(keywords)));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "user-agent, browser", "storage, fragments", "email, mailing"})
  void ignoresOtherKeywords(final String keywords) {
    Assertions.assertFalse(PypiCategoryMapper.isAiRelated(keywords(keywords)));
  }

  @Test
  void mapsKeywordsToSeveralCategories() {
    Assertions.assertEquals(
        Set.of(AiCategory.MCP, AiCategory.LLM_FRAMEWORK),
        PypiCategoryMapper.categories(keywords("agent, fastmcp, llm, mcp, mcp client")));
    Assertions.assertEquals(
        Set.of(AiCategory.VECTOR_STORE),
        PypiCategoryMapper.categories(keywords("search, nearest-neighbors, clustering")));
  }

  @Test
  void ignoresTermsThatOnlyNameAnIntegration() {
    Assertions.assertEquals(
        Set.of(AiCategory.VECTOR_STORE),
        PypiCategoryMapper.categories(keywords("vector database, langchain, RAG")));
  }

  @Test
  void matchesWholeTermsOnly() {
    Assertions.assertEquals(
        Set.of(), PypiCategoryMapper.categories(keywords("storage, reagents, mcpx")));
  }

  private static PypiMetadata keywords(final String keywords) {
    return new PypiMetadata("a", List.of(), keywords);
  }
}
