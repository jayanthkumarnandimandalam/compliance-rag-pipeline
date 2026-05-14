package com.compliance.rag.model;

import java.time.Instant;
import java.util.List;

/**
 * The final result returned to the user after the full RAG pipeline executes.
 * 
 * Contains:
 * - The generated answer
 * - Citations (proof of where each claim came from)
 * - Confidence score (how much to trust this answer)
 * - Retrieved chunks (for transparency/debugging)
 */
public record QueryResult(
        String answer,                        // The LLM-generated response
        List<Citation> citations,             // Sources backing each claim
        double confidenceScore,               // 0.0 to 1.0 — how confident we are
        String confidenceLevel,               // "HIGH", "MEDIUM", "LOW", "INSUFFICIENT"
        List<RetrievedChunk> retrievedChunks, // What was actually retrieved
        Instant timestamp,                    // When this answer was generated
        String queryId                        // Unique ID for audit trail
) {

    public record Citation(
            String claim,             // The specific sentence/claim in the answer
            String source,            // e.g., "GDPR Article 17(1)"
            String documentVersion,   // Which version was cited
            double relevanceScore     // How relevant this source was (0.0-1.0)
    ) {}

    public record RetrievedChunk(
            String chunkId,
            String content,
            double similarityScore,
            String source
    ) {}
}
