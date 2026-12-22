package net.explorviz.code.analysis.dependencies;

import java.util.List;
import net.explorviz.code.proto.AiCategory;
import net.explorviz.code.proto.LibraryData;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class AiDependencyCatalogTest {

  @ParameterizedTest
  @CsvSource({
    "openai, OpenAI, LLM_CLIENT",
    "anthropic, Anthropic, LLM_CLIENT",
    "langchain, LangChain, LLM_FRAMEWORK",
    "langchain-anthropic, LangChain, LLM_FRAMEWORK",
    "llama-index-llms-openai, LlamaIndex, LLM_FRAMEWORK",
    "guardrails-ai, Guardrails AI, LLM_FRAMEWORK",
    "letta, Letta, LLM_FRAMEWORK",
    "mem0ai, Mem0, LLM_FRAMEWORK",
    "semantic-router, Semantic Router, LLM_FRAMEWORK",
    "torch, PyTorch, ML_FRAMEWORK",
    "flair, Flair, MODEL_LIBRARY",
    "tensorflow-gpu, TensorFlow, ML_FRAMEWORK",
    "scikit-learn, scikit-learn, ML_FRAMEWORK",
    "transformers, Hugging Face Transformers, MODEL_LIBRARY",
    "onnxruntime-gpu, ONNX Runtime, INFERENCE_RUNTIME",
    "faiss-cpu, FAISS, VECTOR_STORE",
    "fastmcp, FastMCP, MCP",
    "opentelemetry-instrumentation-openai-v2, OpenTelemetry GenAI Instrumentation, AI_OPERATIONS"
  })
  void classifiesKnownAiPackages(
      final String packageName, final String libraryName, final AiCategory category) {
    final LibraryData library = AiDependencyCatalog.classify(packageName).orElseThrow();

    Assertions.assertEquals(libraryName, library.getName());
    Assertions.assertEquals(List.of(category), library.getAiCategoriesList());
  }

  @Test
  void classifiesNamesAsWritten() {
    Assertions.assertTrue(AiDependencyCatalog.classify("Sentence_Transformers").isPresent());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "flask",
        "numpy",
        "requests",
        "langchainify",
        "opentelemetry-instrumentation-flask",
        "torchmetrics-unrelated-name"
      })
  void doesNotClassifyOtherPackages(final String packageName) {
    Assertions.assertTrue(AiDependencyCatalog.classify(packageName).isEmpty());
  }

  @Test
  void normalizesNamesAsInPep503() {
    Assertions.assertEquals("friendly-bard", AiDependencyCatalog.normalizeName("Friendly-Bard"));
    Assertions.assertEquals("friendly-bard", AiDependencyCatalog.normalizeName("FRIENDLY-BARD"));
    Assertions.assertEquals("friendly-bard", AiDependencyCatalog.normalizeName("friendly.bard"));
    Assertions.assertEquals("friendly-bard", AiDependencyCatalog.normalizeName("friendly_bard"));
    Assertions.assertEquals("friendly-bard", AiDependencyCatalog.normalizeName("friendly--bard"));
    Assertions.assertEquals(
        "friendly-bard", AiDependencyCatalog.normalizeName("FrIeNdLy-._.-bArD"));
  }
}
