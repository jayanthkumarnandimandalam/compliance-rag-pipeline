package com.compliance.rag.generation;

import com.compliance.rag.store.VectorStore.ScoredChunk;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Builds prompts for the compliance RAG system.
 * 
 * WHY a dedicated PromptBuilder?
 * - Prompts are the most critical part of RAG quality
 * - They need to be versioned, tested, and iterated on
 * - Separating prompt logic from LLM calling allows A/B testing prompts
 * - Different question types might need different prompt strategies
 * 
 * KEY PRINCIPLES for compliance prompts:
 * 1. NEVER let the LLM generate facts from its training data
 * 2. ALWAYS instruct it to answer ONLY from provided context
 * 3. REQUIRE citations for every claim
 * 4. INSTRUCT it to say "insufficient information" when context is lacking
 */
@Component
public class PromptBuilder {

    /**
     * System prompt — defines the LLM's behavior.
     * This is the most important piece of the entire system.
     */
    private static final String SYSTEM_PROMPT = """
            You are a regulatory compliance assistant. Your role is to answer compliance 
            questions accurately using ONLY the provided context documents.
            
            CRITICAL RULES:
            1. Answer ONLY based on the provided context. Do NOT use your training knowledge.
            2. For EVERY claim you make, cite the source using [SOURCE_N] format.
            3. If the context does not contain enough information to answer, say: 
               "INSUFFICIENT_CONTEXT: I cannot find enough information in the available 
               documents to answer this question confidently."
            4. If sources conflict, explicitly state the conflict and cite both sources.
            5. Be precise — use exact article numbers, section references, and dates.
            6. Distinguish between what the regulation REQUIRES vs what it RECOMMENDS.
            
            RESPONSE FORMAT:
            - Start with a direct answer to the question
            - Support each point with citations [SOURCE_N]
            - End with a confidence assessment: HIGH, MEDIUM, or LOW
            - If LOW, explain what additional information would be needed
            """;

    /**
     * Build the complete system prompt.
     */
    public String getSystemPrompt() {
        return SYSTEM_PROMPT;
    }

    /**
     * Build the user message with retrieved context.
     * 
     * Format:
     * --- CONTEXT DOCUMENTS ---
     * [SOURCE_1] (GDPR, Article 17, v2024): "text..."
     * [SOURCE_2] (Internal Policy, Section 3, v3.2): "text..."
     * --- END CONTEXT ---
     * 
     * QUESTION: {user's question}
     */
    public String buildUserMessage(String query, List<ScoredChunk> retrievedChunks) {
        StringBuilder sb = new StringBuilder();

        sb.append("--- CONTEXT DOCUMENTS ---\n\n");

        for (int i = 0; i < retrievedChunks.size(); i++) {
            ScoredChunk scored = retrievedChunks.get(i);
            var meta = scored.chunk().metadata();

            sb.append(String.format("[SOURCE_%d] (%s, %s, %s, version: %s, status: %s)\n",
                    i + 1,
                    meta.source(),
                    meta.section(),
                    meta.subsection(),
                    meta.version(),
                    meta.status()));
            sb.append("\"").append(scored.chunk().content()).append("\"\n");
            sb.append(String.format("(Relevance score: %.4f)\n\n", scored.score()));
        }

        sb.append("--- END CONTEXT ---\n\n");
        sb.append("QUESTION: ").append(query);

        return sb.toString();
    }
}
