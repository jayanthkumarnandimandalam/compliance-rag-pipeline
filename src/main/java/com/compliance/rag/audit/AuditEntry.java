package com.compliance.rag.audit;

import java.time.Instant;
import java.util.List;

/**
 * Immutable audit record for every Q&A interaction.
 * 
 * WHY audit everything?
 * - Compliance requirement: prove what sources were used for each answer
 * - Debugging: when an answer is wrong, trace back to see what went wrong
 * - Analytics: which questions are asked most? Which documents are most cited?
 * - Legal protection: if a decision was made based on this system's answer,
 *   you can prove what information was available at that time
 */
public record AuditEntry(
        String queryId,                   // Unique ID for this interaction
        String userId,                    // Who asked (for access control audit)
        String question,                  // The original question
        List<String> retrievedChunkIds,   // Which chunks were retrieved
        List<String> retrievedSources,    // Source documents used
        String promptSent,                // The exact prompt sent to the LLM
        String rawAnswer,                 // The LLM's raw response
        double confidenceScore,           // System's confidence in the answer
        int inputTokens,                  // Cost tracking
        int outputTokens,                 // Cost tracking
        Instant timestamp                 // When this happened
) {}
