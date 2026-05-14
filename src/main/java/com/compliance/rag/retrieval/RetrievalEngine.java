package com.compliance.rag.retrieval;

import com.compliance.rag.config.RagConfig;
import com.compliance.rag.embedding.EmbeddingService;
import com.compliance.rag.store.VectorStore;
import com.compliance.rag.store.VectorStore.ScoredChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Retrieval engine — finds the most relevant chunks for a user query.
 * 
 * Supports TWO retrieval modes:
 * 1. VECTOR-ONLY: Pure cosine similarity search (good for semantic queries)
 * 2. HYBRID: Vector + keyword search combined (best for compliance queries)
 * 
 * WHY HYBRID is better for compliance:
 * - "Article 17" → keyword search finds exact match instantly
 * - "right to delete data" → vector search finds semantic match
 * - Combined: catches BOTH types of queries
 * 
 * The vectorWeight parameter controls the balance:
 * - 0.7 = 70% vector + 30% keyword (default — good for most compliance queries)
 * - 0.9 = mostly semantic (good for conceptual questions)
 * - 0.3 = mostly keyword (good for specific article lookups)
 */
@Service
public class RetrievalEngine {

    private static final Logger log = LoggerFactory.getLogger(RetrievalEngine.class);

    private static final double DEFAULT_VECTOR_WEIGHT = 0.7;

    private final EmbeddingService embeddingService;
    private final VectorStore vectorStore;
    private final RagConfig ragConfig;

    public RetrievalEngine(EmbeddingService embeddingService,
                           VectorStore vectorStore,
                           RagConfig ragConfig) {
        this.embeddingService = embeddingService;
        this.vectorStore = vectorStore;
        this.ragConfig = ragConfig;
    }

    /**
     * Retrieve relevant chunks using HYBRID search (default).
     * Combines vector similarity with keyword matching.
     */
    public List<ScoredChunk> retrieve(String query) {
        return retrieve(query, Map.of("status", "CURRENT"));
    }

    /**
     * Retrieve with custom metadata filters using hybrid search.
     */
    public List<ScoredChunk> retrieve(String query, Map<String, String> filters) {
        log.info("Retrieving for query: '{}' (hybrid mode)", truncate(query, 100));

        // Step 1: Embed the query
        float[] queryEmbedding = embeddingService.embedQuery(query);
        log.debug("Query embedded ({} dimensions)", queryEmbedding.length);

        // Step 2: Hybrid search (vector + keyword)
        int topK = ragConfig.getRetrieval().getTopK();

        List<ScoredChunk> results = vectorStore.hybridSearch(
                queryEmbedding, query, topK, DEFAULT_VECTOR_WEIGHT, new HashMap<>(filters));

        log.info("Retrieved {} chunks via hybrid search (topK={})", results.size(), topK);
        logResults(results);

        return results;
    }

    /**
     * Vector-only retrieval (fallback or for specific use cases).
     */
    public List<ScoredChunk> retrieveVectorOnly(String query, Map<String, String> filters) {
        log.info("Retrieving for query: '{}' (vector-only mode)", truncate(query, 100));

        float[] queryEmbedding = embeddingService.embedQuery(query);
        int topK = ragConfig.getRetrieval().getTopK();
        double threshold = ragConfig.getRetrieval().getSimilarityThreshold();

        List<ScoredChunk> results = vectorStore.search(
                queryEmbedding, topK, threshold, new HashMap<>(filters));

        log.info("Retrieved {} chunks via vector search (threshold={}, topK={})",
                results.size(), threshold, topK);
        logResults(results);

        return results;
    }

    private void logResults(List<ScoredChunk> results) {
        for (int i = 0; i < results.size(); i++) {
            ScoredChunk sc = results.get(i);
            log.debug("  [{}] score={} source={} section={}",
                    i + 1, String.format("%.4f", sc.score()),
                    sc.chunk().metadata().source(),
                    sc.chunk().metadata().section());
        }
    }

    private String truncate(String text, int maxLength) {
        return text.length() > maxLength ? text.substring(0, maxLength) + "..." : text;
    }
}
