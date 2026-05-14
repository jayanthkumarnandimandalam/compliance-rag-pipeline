package com.compliance.rag.store;

import com.compliance.rag.model.DocumentChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

/**
 * In-memory vector store — used for LOCAL DEVELOPMENT and TESTING only.
 * 
 * Activated when: rag.vector-store.type=in-memory (default in dev profile)
 * 
 * WHY keep this alongside OpenSearch?
 * 1. Run locally without AWS infrastructure
 * 2. Unit tests don't need a running OpenSearch cluster
 * 3. Fast iteration during development
 * 4. Demonstrates the Strategy pattern — same interface, different backends
 * 
 * LIMITATIONS (why prod uses OpenSearch):
 * - Linear search O(n) — OpenSearch uses HNSW algorithm O(log n)
 * - All data in RAM — OpenSearch persists to disk
 * - No hybrid search — OpenSearch combines k-NN + BM25
 * - Single JVM — OpenSearch is distributed
 * - Lost on restart — OpenSearch persists
 */
@Component
@ConditionalOnProperty(name = "rag.vector-store.type", havingValue = "in-memory", matchIfMissing = true)
public class InMemoryVectorStore implements VectorStore {

    private static final Logger log = LoggerFactory.getLogger(InMemoryVectorStore.class);

    private final List<DocumentChunk> chunks = new CopyOnWriteArrayList<>();

    @Override
    public void store(DocumentChunk chunk) {
        chunks.add(chunk);
        log.debug("Stored chunk: {} (total: {})", chunk.id(), chunks.size());
    }

    @Override
    public void storeAll(List<DocumentChunk> newChunks) {
        chunks.addAll(newChunks);
        log.info("Stored {} chunks (total: {})", newChunks.size(), chunks.size());
    }

    @Override
    public List<ScoredChunk> search(float[] queryEmbedding, int topK, double similarityThreshold) {
        return search(queryEmbedding, topK, similarityThreshold, Collections.emptyMap());
    }

    @Override
    public List<ScoredChunk> search(float[] queryEmbedding, int topK, double similarityThreshold,
                                    Map<String, String> metadataFilters) {
        return chunks.stream()
                .filter(chunk -> matchesFilters(chunk, metadataFilters))
                .map(chunk -> new ScoredChunk(chunk, cosineSimilarity(queryEmbedding, chunk.embedding())))
                .filter(scored -> scored.score() >= similarityThreshold)
                .sorted(Comparator.comparingDouble(ScoredChunk::score).reversed())
                .limit(topK)
                .collect(Collectors.toList());
    }

    /**
     * Hybrid search fallback for in-memory store.
     * 
     * Since we don't have BM25 in memory, we simulate hybrid by:
     * 1. Vector search (cosine similarity)
     * 2. Simple keyword matching (contains query terms)
     * 3. Combine scores with weighting
     * 
     * This is a simplified version — OpenSearch does this properly with BM25.
     */
    @Override
    public List<ScoredChunk> hybridSearch(float[] queryEmbedding, String queryText, int topK,
                                           double vectorWeight, Map<String, String> metadataFilters) {
        double keywordWeight = 1.0 - vectorWeight;
        String[] queryTerms = queryText.toLowerCase().split("\\s+");

        return chunks.stream()
                .filter(chunk -> matchesFilters(chunk, metadataFilters))
                .map(chunk -> {
                    double vectorScore = cosineSimilarity(queryEmbedding, chunk.embedding());
                    double keywordScore = calculateKeywordScore(chunk.content(), queryTerms);
                    double combinedScore = (vectorScore * vectorWeight) + (keywordScore * keywordWeight);
                    return new ScoredChunk(chunk, combinedScore);
                })
                .filter(scored -> scored.score() > 0.0)
                .sorted(Comparator.comparingDouble(ScoredChunk::score).reversed())
                .limit(topK)
                .collect(Collectors.toList());
    }

    @Override
    public int size() {
        return chunks.size();
    }

    @Override
    public void clear() {
        chunks.clear();
        log.info("Vector store cleared");
    }

    /**
     * Cosine Similarity — core algorithm of vector search.
     * 
     * cos(θ) = (A · B) / (|A| × |B|)
     * 
     * Returns value between -1.0 and 1.0:
     *   1.0 = identical meaning
     *   0.0 = unrelated
     *  -1.0 = opposite meaning
     */
    private double cosineSimilarity(float[] vectorA, float[] vectorB) {
        if (vectorA == null || vectorB == null) return 0.0;
        if (vectorA.length != vectorB.length) {
            throw new IllegalArgumentException(
                    "Vector dimensions don't match: " + vectorA.length + " vs " + vectorB.length);
        }

        double dotProduct = 0.0;
        double magnitudeA = 0.0;
        double magnitudeB = 0.0;

        for (int i = 0; i < vectorA.length; i++) {
            dotProduct += vectorA[i] * vectorB[i];
            magnitudeA += vectorA[i] * vectorA[i];
            magnitudeB += vectorB[i] * vectorB[i];
        }

        magnitudeA = Math.sqrt(magnitudeA);
        magnitudeB = Math.sqrt(magnitudeB);

        if (magnitudeA == 0.0 || magnitudeB == 0.0) return 0.0;

        return dotProduct / (magnitudeA * magnitudeB);
    }

    /**
     * Simple keyword scoring — counts how many query terms appear in the content.
     * Normalized to 0.0-1.0 range.
     * 
     * This is a VERY simplified version of BM25.
     * OpenSearch uses proper BM25 with term frequency and document length normalization.
     */
    private double calculateKeywordScore(String content, String[] queryTerms) {
        if (queryTerms.length == 0) return 0.0;
        String lowerContent = content.toLowerCase();
        long matches = Arrays.stream(queryTerms)
                .filter(lowerContent::contains)
                .count();
        return (double) matches / queryTerms.length;
    }

    private boolean matchesFilters(DocumentChunk chunk, Map<String, String> filters) {
        if (filters.isEmpty()) return true;

        DocumentChunk.DocumentMetadata meta = chunk.metadata();
        for (Map.Entry<String, String> filter : filters.entrySet()) {
            String value = switch (filter.getKey()) {
                case "status" -> meta.status();
                case "source" -> meta.source();
                case "documentType" -> meta.documentType();
                case "version" -> meta.version();
                default -> null;
            };
            if (value == null || !value.equalsIgnoreCase(filter.getValue())) {
                return false;
            }
        }
        return true;
    }
}
