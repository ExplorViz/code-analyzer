package net.explorviz.code.analysis.dependencies;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;
import net.explorviz.code.proto.AiCategory;
import net.explorviz.code.proto.LibraryData;

/**
 * Predefined classification of Python packages that provide AI functionality. Packages are looked
 * up by their normalized name, first exactly and then by prefix for package families such as {@code
 * langchain-*}.
 */
public final class AiDependencyCatalog {

  private static final Pattern NAME_SEPARATORS = Pattern.compile("[-_.]+");

  private static final Map<String, LibraryData> PACKAGES = new HashMap<>();
  private static final Map<String, LibraryData> PREFIXES = new LinkedHashMap<>();

  static {
    // Client SDKs of model providers
    packages("OpenAI", AiCategory.LLM_CLIENT, "openai");
    packages("Anthropic", AiCategory.LLM_CLIENT, "anthropic");
    packages(
        "Google Gen AI",
        AiCategory.LLM_CLIENT,
        "google-genai",
        "google-generativeai",
        "google-cloud-aiplatform",
        "vertexai");
    packages("Mistral AI", AiCategory.LLM_CLIENT, "mistralai");
    packages("Cohere", AiCategory.LLM_CLIENT, "cohere");
    packages("Groq", AiCategory.LLM_CLIENT, "groq");
    packages("Ollama", AiCategory.LLM_CLIENT, "ollama");
    packages("Together AI", AiCategory.LLM_CLIENT, "together");
    packages("Replicate", AiCategory.LLM_CLIENT, "replicate");
    packages("Fireworks AI", AiCategory.LLM_CLIENT, "fireworks-ai");
    packages("Voyage AI", AiCategory.LLM_CLIENT, "voyageai");
    packages("Azure AI Inference", AiCategory.LLM_CLIENT, "azure-ai-inference");
    packages("LiteLLM", AiCategory.LLM_CLIENT, "litellm");

    // Orchestration and agent frameworks
    packages("LangChain", AiCategory.LLM_FRAMEWORK, "langchain");
    prefix("LangChain", AiCategory.LLM_FRAMEWORK, "langchain-");
    packages("LangGraph", AiCategory.LLM_FRAMEWORK, "langgraph");
    prefix("LangGraph", AiCategory.LLM_FRAMEWORK, "langgraph-");
    packages("LlamaIndex", AiCategory.LLM_FRAMEWORK, "llama-index");
    prefix("LlamaIndex", AiCategory.LLM_FRAMEWORK, "llama-index-");
    packages("Haystack", AiCategory.LLM_FRAMEWORK, "haystack-ai", "farm-haystack");
    packages("Semantic Kernel", AiCategory.LLM_FRAMEWORK, "semantic-kernel");
    packages("CrewAI", AiCategory.LLM_FRAMEWORK, "crewai");
    prefix("CrewAI", AiCategory.LLM_FRAMEWORK, "crewai-");
    packages("AutoGen", AiCategory.LLM_FRAMEWORK, "autogen", "pyautogen", "ag2");
    prefix("AutoGen", AiCategory.LLM_FRAMEWORK, "autogen-");
    packages("DSPy", AiCategory.LLM_FRAMEWORK, "dspy", "dspy-ai");
    packages("Pydantic AI", AiCategory.LLM_FRAMEWORK, "pydantic-ai", "pydantic-ai-slim");
    packages("smolagents", AiCategory.LLM_FRAMEWORK, "smolagents");
    packages("OpenAI Agents SDK", AiCategory.LLM_FRAMEWORK, "openai-agents");
    packages("Claude Agent SDK", AiCategory.LLM_FRAMEWORK, "claude-agent-sdk");
    packages("Google ADK", AiCategory.LLM_FRAMEWORK, "google-adk");
    packages("Agno", AiCategory.LLM_FRAMEWORK, "agno");
    packages("Instructor", AiCategory.LLM_FRAMEWORK, "instructor");
    packages("Guidance", AiCategory.LLM_FRAMEWORK, "guidance");
    packages("Guardrails AI", AiCategory.LLM_FRAMEWORK, "guardrails-ai");
    packages("Letta", AiCategory.LLM_FRAMEWORK, "letta");
    packages("Mem0", AiCategory.LLM_FRAMEWORK, "mem0ai");
    packages("Semantic Router", AiCategory.LLM_FRAMEWORK, "semantic-router");

    // Training and machine learning frameworks
    packages("PyTorch", AiCategory.ML_FRAMEWORK, "torch", "torchvision", "torchaudio", "torchtext");
    prefix("PyTorch", AiCategory.ML_FRAMEWORK, "torch-");
    packages("PyTorch Lightning", AiCategory.ML_FRAMEWORK, "lightning", "pytorch-lightning");
    packages("TensorFlow", AiCategory.ML_FRAMEWORK, "tensorflow", "tf-keras");
    prefix("TensorFlow", AiCategory.ML_FRAMEWORK, "tensorflow-");
    packages("Keras", AiCategory.ML_FRAMEWORK, "keras");
    packages("JAX", AiCategory.ML_FRAMEWORK, "jax", "jaxlib", "flax", "optax");
    packages("scikit-learn", AiCategory.ML_FRAMEWORK, "scikit-learn", "sklearn");
    packages("XGBoost", AiCategory.ML_FRAMEWORK, "xgboost");
    packages("LightGBM", AiCategory.ML_FRAMEWORK, "lightgbm");
    packages("CatBoost", AiCategory.ML_FRAMEWORK, "catboost");
    packages("ONNX", AiCategory.ML_FRAMEWORK, "onnx");
    packages("PaddlePaddle", AiCategory.ML_FRAMEWORK, "paddlepaddle", "paddlepaddle-gpu");
    packages("MXNet", AiCategory.ML_FRAMEWORK, "mxnet");

    // Pretrained models, tokenizers and model hubs
    packages("Hugging Face Transformers", AiCategory.MODEL_LIBRARY, "transformers");
    packages("Hugging Face Hub", AiCategory.MODEL_LIBRARY, "huggingface-hub");
    packages("Hugging Face Datasets", AiCategory.MODEL_LIBRARY, "datasets");
    packages("Hugging Face Tokenizers", AiCategory.MODEL_LIBRARY, "tokenizers");
    packages("Hugging Face Accelerate", AiCategory.MODEL_LIBRARY, "accelerate");
    packages("PEFT", AiCategory.MODEL_LIBRARY, "peft");
    packages("TRL", AiCategory.MODEL_LIBRARY, "trl");
    packages("Diffusers", AiCategory.MODEL_LIBRARY, "diffusers");
    packages("Safetensors", AiCategory.MODEL_LIBRARY, "safetensors");
    packages("Sentence Transformers", AiCategory.MODEL_LIBRARY, "sentence-transformers");
    packages("tiktoken", AiCategory.MODEL_LIBRARY, "tiktoken");
    packages("spaCy", AiCategory.MODEL_LIBRARY, "spacy");
    prefix("spaCy", AiCategory.MODEL_LIBRARY, "spacy-");
    packages("NLTK", AiCategory.MODEL_LIBRARY, "nltk");
    packages("Gensim", AiCategory.MODEL_LIBRARY, "gensim");
    packages("Flair", AiCategory.MODEL_LIBRARY, "flair");
    packages("timm", AiCategory.MODEL_LIBRARY, "timm");
    packages("Ultralytics", AiCategory.MODEL_LIBRARY, "ultralytics");
    packages("Whisper", AiCategory.MODEL_LIBRARY, "openai-whisper", "faster-whisper");

    // Local model execution
    packages("vLLM", AiCategory.INFERENCE_RUNTIME, "vllm");
    packages("SGLang", AiCategory.INFERENCE_RUNTIME, "sglang");
    packages("llama.cpp", AiCategory.INFERENCE_RUNTIME, "llama-cpp-python");
    packages("ONNX Runtime", AiCategory.INFERENCE_RUNTIME, "onnxruntime");
    prefix("ONNX Runtime", AiCategory.INFERENCE_RUNTIME, "onnxruntime-");
    packages("TensorRT", AiCategory.INFERENCE_RUNTIME, "tensorrt");
    packages("OpenVINO", AiCategory.INFERENCE_RUNTIME, "openvino");
    packages("CTransformers", AiCategory.INFERENCE_RUNTIME, "ctransformers");
    packages("GPT4All", AiCategory.INFERENCE_RUNTIME, "gpt4all");
    packages("MLX", AiCategory.INFERENCE_RUNTIME, "mlx", "mlx-lm");
    packages("bitsandbytes", AiCategory.INFERENCE_RUNTIME, "bitsandbytes");

    // Vector databases and similarity search
    packages("Chroma", AiCategory.VECTOR_STORE, "chromadb");
    packages("FAISS", AiCategory.VECTOR_STORE, "faiss");
    prefix("FAISS", AiCategory.VECTOR_STORE, "faiss-");
    packages("Pinecone", AiCategory.VECTOR_STORE, "pinecone", "pinecone-client");
    packages("Qdrant", AiCategory.VECTOR_STORE, "qdrant-client");
    packages("Weaviate", AiCategory.VECTOR_STORE, "weaviate-client");
    packages("Milvus", AiCategory.VECTOR_STORE, "pymilvus");
    packages("pgvector", AiCategory.VECTOR_STORE, "pgvector");
    packages("LanceDB", AiCategory.VECTOR_STORE, "lancedb");
    packages("Redis Vector Library", AiCategory.VECTOR_STORE, "redisvl");
    packages("hnswlib", AiCategory.VECTOR_STORE, "hnswlib");

    // Model Context Protocol
    packages("Model Context Protocol", AiCategory.MCP, "mcp");
    packages("FastMCP", AiCategory.MCP, "fastmcp");

    // Tracing, evaluation and experiment tracking
    packages("LangSmith", AiCategory.AI_OPERATIONS, "langsmith");
    packages("Langfuse", AiCategory.AI_OPERATIONS, "langfuse");
    packages("MLflow", AiCategory.AI_OPERATIONS, "mlflow", "mlflow-skinny");
    packages("Weights & Biases", AiCategory.AI_OPERATIONS, "wandb");
    packages("OpenLLMetry", AiCategory.AI_OPERATIONS, "traceloop-sdk");
    packages("OpenLIT", AiCategory.AI_OPERATIONS, "openlit");
    packages("Arize Phoenix", AiCategory.AI_OPERATIONS, "arize-phoenix");
    prefix("OpenInference", AiCategory.AI_OPERATIONS, "openinference-");
    packages(
        "OpenTelemetry GenAI Instrumentation",
        AiCategory.AI_OPERATIONS,
        "opentelemetry-instrumentation-openai",
        "opentelemetry-instrumentation-openai-v2",
        "opentelemetry-instrumentation-anthropic",
        "opentelemetry-instrumentation-google-genai",
        "opentelemetry-instrumentation-vertexai",
        "opentelemetry-instrumentation-bedrock",
        "opentelemetry-instrumentation-langchain",
        "opentelemetry-instrumentation-llamaindex");
    packages("Ragas", AiCategory.AI_OPERATIONS, "ragas");
    packages("DeepEval", AiCategory.AI_OPERATIONS, "deepeval");
    packages("TruLens", AiCategory.AI_OPERATIONS, "trulens");
    prefix("TruLens", AiCategory.AI_OPERATIONS, "trulens-");
    packages("Opik", AiCategory.AI_OPERATIONS, "opik");
  }

  private AiDependencyCatalog() {}

  /**
   * Normalizes a Python package name, so that e.g. {@code LangChain_OpenAI} and {@code
   * langchain-openai} refer to the same package.
   *
   * @param name the package name as written
   * @return the lower-case name with runs of {@code -}, {@code _} and {@code .} replaced by {@code
   *     -}
   */
  public static String normalizeName(final String name) {
    return NAME_SEPARATORS.matcher(name).replaceAll("-").toLowerCase(Locale.ROOT);
  }

  /**
   * Looks up whether a package is a known AI library.
   *
   * @param packageName the package name, normalized or as written
   * @return the AI library the package belongs to, or empty if it is not known as AI-related
   */
  public static Optional<LibraryData> classify(final String packageName) {
    final String name = normalizeName(packageName);
    final LibraryData library = PACKAGES.get(name);
    if (library != null) {
      return Optional.of(library);
    }
    for (final Map.Entry<String, LibraryData> prefix : PREFIXES.entrySet()) {
      if (name.startsWith(prefix.getKey())) {
        return Optional.of(prefix.getValue());
      }
    }
    return Optional.empty();
  }

  private static void packages(
      final String libraryName, final AiCategory category, final String... packageNames) {
    final LibraryData library = library(libraryName, category);
    for (final String packageName : packageNames) {
      PACKAGES.put(packageName, library);
    }
  }

  private static void prefix(
      final String libraryName, final AiCategory category, final String packagePrefix) {
    PREFIXES.put(packagePrefix, library(libraryName, category));
  }

  private static LibraryData library(final String name, final AiCategory category) {
    return LibraryData.newBuilder().setName(name).addAiCategories(category).build();
  }
}
