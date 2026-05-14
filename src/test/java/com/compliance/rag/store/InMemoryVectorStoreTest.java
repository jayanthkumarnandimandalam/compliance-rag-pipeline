package com.compliance.rag.store;

import com.compliance.rag.model.DocumentChunk;
import com.compliance.rag.store.VectorStore.ScoredChunk;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for InMemoryVectorStore.
 * 
 * These tests verify:
 * 1. Storage works correctly
 * 2. Cosine similarity search returns correct results
 * 3. Metadata filtering works
 * 4. Threshold filtering works
 * 5. Top-K limiting works
 * 6. Hybrid search (vector + keyword) works
 */
class InMemoryVectorStoreTest {

    private InMemoryVectorStore store;

    @BeforeEach
    void setUp() {
        store = new InMemoryVectorStore();
    }

    @Test
    @DisplayName("Should store and retrieve chunks")
    void shouldStoreAndRetrieve() {
        DocumentChunk chunk = createChunk("test-1", "Some content", new float[]{1.0f, 0.0f, 0.0f});
        store.store(chunk);
        assertEquals(1, store.size());
    }

    @Test
    @DisplayName("Should find similar vectors with high cosine similarity")
    void shouldFindSimilarVectors() {
        store.store(createChunk("similar", "GDPR Article 17 erasure", new float[]{0.9f, 0.8f, 0.1f}));
        store.store(createChunk("different", "Network bandwidth", new float[]{0.1f, 0.2f, 0.9f}));

        float[] query = new float[]{0.85f, 0.75f, 0.15f};

        List<ScoredChunk> results = store.search(query, 2, 0.0);

        assertEquals(2, results.size());
        assertEquals("similar", results.get(0).chunk().id());
        assertTrue(results.get(0).score() > results.get(1).score());
    }

    @Test
    @DisplayName("Should filter by similarity threshold")
    void shouldFilterByThreshold() {
        store.store(createChunk("high", "Right to erasure", new float[]{0.9f, 0.8f, 0.1f}));
        store.store(createChunk("low", "Network config", new float[]{0.1f, 0.2f, 0.9f}));

        float[] query = new float[]{0.85f, 0.75f, 0.15f};

        List<ScoredChunk> results = store.search(query, 10, 0.9);

        assertEquals(1, results.size());
        assertEquals("high", results.get(0).chunk().id());
    }

    @Test
    @DisplayName("Should respect top-K limit")
    void shouldRespectTopK() {
        for (int i = 0; i < 10; i++) {
            store.store(createChunk("chunk-" + i, "Content " + i,
                    new float[]{0.5f + i * 0.05f, 0.5f, 0.1f}));
        }

        float[] query = new float[]{1.0f, 0.5f, 0.1f};
        List<ScoredChunk> results = store.search(query, 3, 0.0);

        assertEquals(3, results.size());
    }

    @Test
    @DisplayName("Should filter by metadata")
    void shouldFilterByMetadata() {
        store.store(createChunkWithStatus("current-1", "Current doc",
                new float[]{0.9f, 0.8f, 0.1f}, "CURRENT"));
        store.store(createChunkWithStatus("superseded-1", "Old doc",
                new float[]{0.85f, 0.75f, 0.15f}, "SUPERSEDED"));

        float[] query = new float[]{0.9f, 0.8f, 0.1f};

        List<ScoredChunk> results = store.search(query, 10, 0.0, Map.of("status", "CURRENT"));

        assertEquals(1, results.size());
        assertEquals("current-1", results.get(0).chunk().id());
    }

    @Test
    @DisplayName("Should return empty list when no chunks match threshold")
    void shouldReturnEmptyWhenNoMatch() {
        store.store(createChunk("chunk-1", "Content", new float[]{0.1f, 0.2f, 0.9f}));

        float[] query = new float[]{0.9f, 0.8f, 0.1f};

        List<ScoredChunk> results = store.search(query, 10, 0.99);

        assertTrue(results.isEmpty());
    }

    @Test
    @DisplayName("Hybrid search should boost results matching keywords")
    void hybridSearchShouldBoostKeywordMatches() {
        // Chunk with keyword match but lower vector similarity
        store.store(createChunk("keyword-match", "Article 17 right to erasure GDPR",
                new float[]{0.5f, 0.5f, 0.5f}));
        // Chunk with higher vector similarity but no keyword match
        store.store(createChunk("vector-match", "Data processing requirements",
                new float[]{0.9f, 0.8f, 0.1f}));

        float[] query = new float[]{0.85f, 0.75f, 0.15f};

        // With hybrid search, keyword match should get boosted
        List<ScoredChunk> results = store.hybridSearch(
                query, "Article 17", 2, 0.5, Map.of());

        assertEquals(2, results.size());
        // The keyword-matching chunk should rank higher due to keyword boost
        assertEquals("keyword-match", results.get(0).chunk().id());
    }

    @Test
    @DisplayName("Should clear all chunks")
    void shouldClearAllChunks() {
        store.store(createChunk("1", "Content", new float[]{1.0f, 0.0f, 0.0f}));
        store.store(createChunk("2", "Content", new float[]{0.0f, 1.0f, 0.0f}));

        assertEquals(2, store.size());
        store.clear();
        assertEquals(0, store.size());
    }

    // ==================== HELPER METHODS ====================

    private DocumentChunk createChunk(String id, String content, float[] embedding) {
        return new DocumentChunk(id, content, embedding,
                new DocumentChunk.DocumentMetadata(
                        "GDPR", "Test Document", "Article 1", "",
                        "1.0", Instant.now(), "CURRENT", "REGULATION"
                ));
    }

    private DocumentChunk createChunkWithStatus(String id, String content, float[] embedding, String status) {
        return new DocumentChunk(id, content, embedding,
                new DocumentChunk.DocumentMetadata(
                        "GDPR", "Test Document", "Article 1", "",
                        "1.0", Instant.now(), status, "REGULATION"
                ));
    }
}
