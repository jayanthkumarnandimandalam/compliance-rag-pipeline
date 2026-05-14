package com.compliance.rag.api;

import com.compliance.rag.api.dto.IngestionRequest;
import com.compliance.rag.ingestion.IngestionPipeline;
import com.compliance.rag.store.VectorStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * REST controller for document ingestion.
 * 
 * Endpoints:
 * - POST /api/v1/ingest — ingest a new document
 * - GET /api/v1/ingest/status — check how many chunks are stored
 */
@RestController
@RequestMapping("/api/v1/ingest")
public class IngestionController {

    private static final Logger log = LoggerFactory.getLogger(IngestionController.class);

    private final IngestionPipeline ingestionPipeline;
    private final VectorStore vectorStore;

    public IngestionController(IngestionPipeline ingestionPipeline, VectorStore vectorStore) {
        this.ingestionPipeline = ingestionPipeline;
        this.vectorStore = vectorStore;
    }

    /**
     * POST /api/v1/ingest
     * 
     * Ingest a document into the RAG system.
     * The document will be chunked, embedded, and stored.
     */
    @PostMapping
    public ResponseEntity<Map<String, Object>> ingest(@RequestBody IngestionRequest request) {
        log.info("Ingestion request: source={}, title={}", request.source(), request.documentTitle());

        int chunksCreated = ingestionPipeline.ingest(
                request.content(),
                request.source(),
                request.documentTitle(),
                request.documentType()
        );

        return ResponseEntity.ok(Map.of(
                "status", "success",
                "chunksCreated", chunksCreated,
                "totalChunksInStore", vectorStore.size()
        ));
    }

    /**
     * GET /api/v1/ingest/status
     * 
     * Check the current state of the vector store.
     */
    @GetMapping("/status")
    public ResponseEntity<Map<String, Object>> status() {
        return ResponseEntity.ok(Map.of(
                "totalChunks", vectorStore.size(),
                "status", vectorStore.size() > 0 ? "ready" : "empty"
        ));
    }
}
