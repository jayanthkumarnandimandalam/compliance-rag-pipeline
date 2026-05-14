package com.compliance.rag.generation;

/**
 * Strategy interface for LLM generation.
 * 
 * WHY an interface?
 * - Same reason as EmbeddingService — swap implementations
 * - Could use Claude, Llama, Nova, or even a mock for testing
 * - Decouples the pipeline from any specific LLM provider
 */
public interface LLMService {

    /**
     * Generate a response given a system prompt and user message.
     * 
     * @param systemPrompt Instructions for the LLM (e.g., "Answer only from context")
     * @param userMessage The user's question with retrieved context
     * @return The LLM's generated response
     */
    String generate(String systemPrompt, String userMessage);
}
