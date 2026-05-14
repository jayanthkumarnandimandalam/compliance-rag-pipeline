package com.compliance.rag.ingestion;

import com.compliance.rag.embedding.EmbeddingService;
import com.compliance.rag.model.DocumentChunk;
import com.compliance.rag.store.VectorStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Orchestrates the full ingestion pipeline:
 * Document → Chunk → Embed → Store
 * 
 * This is the Pipeline Pattern in action.
 * Each stage is independent and testable.
 */
@Service
public class IngestionPipeline {

    private static final Logger log = LoggerFactory.getLogger(IngestionPipeline.class);

    private final ChunkingEngine chunkingEngine;
    private final EmbeddingService embeddingService;
    private final VectorStore vectorStore;

    public IngestionPipeline(ChunkingEngine chunkingEngine,
                             EmbeddingService embeddingService,
                             VectorStore vectorStore) {
        this.chunkingEngine = chunkingEngine;
        this.embeddingService = embeddingService;
        this.vectorStore = vectorStore;
    }

    /**
     * Ingest a raw text document through the full pipeline.
     * 
     * Flow: Text → Chunk → Embed each chunk → Store in vector store
     * 
     * @return Number of chunks created and stored
     */
    public int ingest(String rawText, String source, String documentTitle, String documentType) {
        log.info("Starting ingestion: source={}, title={}", source, documentTitle);

        // Stage 1: Chunk the document
        List<DocumentChunk> chunks = chunkingEngine.chunk(rawText, source, documentTitle, documentType);
        log.info("Stage 1 (Chunking): Created {} chunks", chunks.size());

        // Stage 2: Embed each chunk
        List<DocumentChunk> embeddedChunks = new ArrayList<>();
        List<String> texts = chunks.stream().map(DocumentChunk::content).toList();
        List<float[]> embeddings = embeddingService.embedDocuments(texts);

        for (int i = 0; i < chunks.size(); i++) {
            DocumentChunk original = chunks.get(i);
            DocumentChunk withEmbedding = new DocumentChunk(
                    original.id(),
                    original.content(),
                    embeddings.get(i),
                    original.metadata()
            );
            embeddedChunks.add(withEmbedding);
        }
        log.info("Stage 2 (Embedding): Embedded {} chunks", embeddedChunks.size());

        // Stage 3: Store in vector store
        vectorStore.storeAll(embeddedChunks);
        log.info("Stage 3 (Storage): Stored {} chunks in vector store", embeddedChunks.size());

        log.info("Ingestion complete: {} chunks from '{}'", embeddedChunks.size(), documentTitle);
        return embeddedChunks.size();
    }
}
