package com.compliance.rag.store;

import com.compliance.rag.model.DocumentChunk;

import java.util.List;
import java.util.Map;

/**
 * Repository interface for vector storage and retrieval.
 * 
 * WHY an interface (Repository Pattern)?
 * - Decouple pipeline from storage implementation
 * - Dev: InMemoryVectorStore (no infrastructure needed)
 * - Prod: OpenSearchVectorStore (AWS managed, scalable, hybrid search)
 * - Test: MockVectorStore (no API calls)
 * - Zero pipeline code changes when you switch storage
 * 
 * WHY OpenSearch over Pinecone?
 * 1. Data stays in YOUR AWS VPC (compliance requirement)
 * 2. Supports HYBRID search (vector + BM25 keyword) in one query
 * 3. Same AWS ecosystem as Bedrock (IAM, billing, monitoring)
 * 4. Metadata filtering with full query DSL
 * 5. No external vendor dependency
 */
public interface VectorStore {

    /**
     * Store a single chunk with its embedding.
     */
    void store(DocumentChunk chunk);

    /**
     * Store multiple chunks (batch operation — more efficient for OpenSearch).
     */
    void storeAll(List<DocumentChunk> chunks);

    /**
     * Search for the most similar chunks to the given query embedding.
     * 
     * @param queryEmbedding The vector representation of the user's question
     * @param topK How many results to return
     * @param similarityThreshold Minimum similarity score (0.0 to 1.0)
     * @return Ranked list of chunks with similarity scores
     */
    List<ScoredChunk> search(float[] queryEmbedding, int topK, double similarityThreshold);

    /**
     * Search with metadata filtering (e.g., only "CURRENT" documents).
     * In OpenSearch, this translates to a filtered k-NN query.
     */
    List<ScoredChunk> search(float[] queryEmbedding, int topK, double similarityThreshold,
                             Map<String, String> metadataFilters);

    /**
     * Hybrid search: combines vector similarity with keyword matching.
     * Only supported by OpenSearch (InMemory falls back to vector-only).
     * 
     * WHY hybrid?
     * - Vector search catches semantic similarity ("erasure" ≈ "deletion")
     * - Keyword search catches exact terms ("Article 17" matches "Article 17")
     * - Together they give ~15-20% better retrieval accuracy
     * 
     * @param queryEmbedding Vector for semantic search
     * @param queryText Original text for keyword search
     * @param topK Number of results
     * @param vectorWeight How much to weight vector results (0.0-1.0)
     */
    List<ScoredChunk> hybridSearch(float[] queryEmbedding, String queryText, int topK,
                                    double vectorWeight, Map<String, String> metadataFilters);

    /**
     * Get total number of stored chunks.
     */
    int size();

    /**
     * Remove all chunks (useful for re-ingestion).
     */
    void clear();

    /**
     * A chunk paired with its similarity score from a search.
     */
    record ScoredChunk(DocumentChunk chunk, double score) {}
}
