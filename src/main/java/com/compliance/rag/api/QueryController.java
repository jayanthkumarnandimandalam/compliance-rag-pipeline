package com.compliance.rag.api;

import com.compliance.rag.api.dto.QueryRequest;
import com.compliance.rag.api.dto.QueryResponse;
import com.compliance.rag.audit.AuditEntry;
import com.compliance.rag.audit.AuditLogger;
import com.compliance.rag.generation.ClaudeLLMService;
import com.compliance.rag.generation.LLMService;
import com.compliance.rag.generation.PromptBuilder;
import com.compliance.rag.model.QueryResult;
import com.compliance.rag.retrieval.RetrievalEngine;
import com.compliance.rag.store.VectorStore.ScoredChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * REST controller for compliance queries.
 * 
 * This is where the full RAG pipeline comes together:
 * Query → Retrieve → Build Prompt → Generate → Audit → Respond
 */
@RestController
@RequestMapping("/api/v1")
public class QueryController {

    private static final Logger log = LoggerFactory.getLogger(QueryController.class);

    private final RetrievalEngine retrievalEngine;
    private final PromptBuilder promptBuilder;
    private final LLMService llmService;
    private final AuditLogger auditLogger;

    public QueryController(RetrievalEngine retrievalEngine,
                           PromptBuilder promptBuilder,
                           LLMService llmService,
                           AuditLogger auditLogger) {
        this.retrievalEngine = retrievalEngine;
        this.promptBuilder = promptBuilder;
        this.llmService = llmService;
        this.auditLogger = auditLogger;
    }

    /**
     * POST /api/v1/query
     * 
     * The main endpoint — ask a compliance question, get a cited answer.
     */
    @PostMapping("/query")
    public ResponseEntity<QueryResponse> query(@RequestBody QueryRequest request) {
        String queryId = UUID.randomUUID().toString();
        log.info("Query received: id={}, user={}, question='{}'",
                queryId, request.userId(), request.question());

        // Step 1: Retrieve relevant chunks
        List<ScoredChunk> retrievedChunks = retrievalEngine.retrieve(request.question());

        if (retrievedChunks.isEmpty()) {
            log.warn("No relevant chunks found for query: {}", request.question());
            QueryResult emptyResult = new QueryResult(
                    "INSUFFICIENT_CONTEXT: No relevant documents found for this question.",
                    List.of(), 0.0, "INSUFFICIENT", List.of(), Instant.now(), queryId
            );
            return ResponseEntity.ok(QueryResponse.from(emptyResult));
        }

        // Step 2: Build the prompt
        String systemPrompt = promptBuilder.getSystemPrompt();
        String userMessage = promptBuilder.buildUserMessage(request.question(), retrievedChunks);

        // Step 3: Generate answer via LLM
        String rawAnswer = llmService.generate(systemPrompt, userMessage);

        // Step 4: Calculate confidence score
        double confidence = calculateConfidence(retrievedChunks, rawAnswer);
        String confidenceLevel = confidence >= 0.8 ? "HIGH" :
                                 confidence >= 0.5 ? "MEDIUM" : "LOW";

        // Step 5: Build result
        List<QueryResult.RetrievedChunk> retrievedInfo = retrievedChunks.stream()
                .map(sc -> new QueryResult.RetrievedChunk(
                        sc.chunk().id(),
                        sc.chunk().content().substring(0, Math.min(200, sc.chunk().content().length())),
                        sc.score(),
                        sc.chunk().metadata().source() + " " + sc.chunk().metadata().section()
                ))
                .toList();

        QueryResult result = new QueryResult(
                rawAnswer, List.of(), confidence, confidenceLevel,
                retrievedInfo, Instant.now(), queryId
        );

        // Step 6: Audit
        AuditEntry audit = new AuditEntry(
                queryId, request.userId(), request.question(),
                retrievedChunks.stream().map(sc -> sc.chunk().id()).toList(),
                retrievedChunks.stream().map(sc -> sc.chunk().metadata().source()).distinct().toList(),
                userMessage, rawAnswer, confidence, 0, 0, Instant.now()
        );
        auditLogger.log(audit);

        return ResponseEntity.ok(QueryResponse.from(result));
    }

    /**
     * Simple confidence scoring based on retrieval quality.
     * 
     * Factors:
     * - Average similarity score of retrieved chunks
     * - Whether the LLM said "INSUFFICIENT_CONTEXT"
     * - Number of chunks retrieved
     */
    private double calculateConfidence(List<ScoredChunk> chunks, String answer) {
        if (answer.contains("INSUFFICIENT_CONTEXT")) return 0.1;

        double avgScore = chunks.stream()
                .mapToDouble(ScoredChunk::score)
                .average()
                .orElse(0.0);

        // Boost confidence if multiple high-quality sources agree
        double sourceBonus = Math.min(chunks.size() * 0.05, 0.15);

        return Math.min(avgScore + sourceBonus, 1.0);
    }
}
