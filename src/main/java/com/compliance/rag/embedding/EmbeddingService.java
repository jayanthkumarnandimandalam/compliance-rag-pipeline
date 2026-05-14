package com.compliance.rag.embedding;

import java.util.List;

/**
 * Strategy interface for embedding text into vectors.
 * 
 * WHY an interface?
 * - Strategy Pattern: swap implementations without changing the pipeline
 * - Dev uses TitanEmbeddingService (cheap)
 * - Prod uses CohereEmbeddingService (better quality)
 * - Tests use a FakeEmbeddingService (no API calls)
 * 
 * WHY separate embedDocument vs embedQuery?
 * - Some models (like Cohere) produce DIFFERENT vectors for documents vs queries
 * - Documents are long, detailed → optimized for being FOUND
 * - Queries are short, question-like → optimized for FINDING
 * - Titan V2 doesn't distinguish, but Cohere does — so our interface supports both
 */
public interface EmbeddingService {

    /**
     * Embed a document chunk (for storage in vector store).
     */
    float[] embedDocument(String text);

    /**
     * Embed a user query (for searching the vector store).
     */
    float[] embedQuery(String query);

    /**
     * Batch embed multiple texts (more efficient — fewer API calls).
     */
    List<float[]> embedDocuments(List<String> texts);

    /**
     * Returns the dimensionality of the embedding model.
     * Used to validate vector store compatibility.
     */
    int getDimensions();
}
