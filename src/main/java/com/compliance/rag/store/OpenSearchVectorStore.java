package com.compliance.rag.store;

import com.compliance.rag.model.DocumentChunk;
import org.opensearch.client.opensearch.OpenSearchClient;
import org.opensearch.client.opensearch._types.FieldValue;
import org.opensearch.client.opensearch._types.query_dsl.Query;
import org.opensearch.client.opensearch.core.*;
import org.opensearch.client.opensearch.core.bulk.BulkOperation;
import org.opensearch.client.opensearch.core.bulk.IndexOperation;
import org.opensearch.client.opensearch.core.search.Hit;
import org.opensearch.client.opensearch.indices.CreateIndexRequest;
import org.opensearch.client.opensearch.indices.ExistsRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;

/**
 * OpenSearch vector store implementation for PRODUCTION use.
 * 
 * Activated when: rag.vector-store.type=opensearch (prod profile)
 * 
 * WHY OpenSearch?
 * 1. HYBRID SEARCH: Combines k-NN (vector) + BM25 (keyword) in ONE query
 *    - Vector catches semantic similarity ("erasure" ≈ "deletion")
 *    - BM25 catches exact terms ("Article 17" matches "Article 17")
 *    - Together: ~15-20% better retrieval than vector-only
 * 
 * 2. SCALABILITY: Distributed, handles millions of chunks
 *    - HNSW algorithm: O(log n) search vs O(n) for in-memory
 *    - Sharding: distribute data across nodes
 *    - Replicas: fault tolerance
 * 
 * 3. PERSISTENCE: Data survives restarts
 *    - Stored on disk with in-memory caching
 *    - Snapshots for backup
 * 
 * 4. METADATA FILTERING: Full query DSL
 *    - Filter BEFORE vector search (reduces computation)
 *    - Complex filters: AND, OR, range, exists
 * 
 * 5. AWS MANAGED: Amazon OpenSearch Service
 *    - No infrastructure to manage
 *    - Auto-scaling, monitoring, backups
 *    - IAM authentication (no passwords)
 *    - VPC deployment (data never leaves your network)
 * 
 * HOW k-NN WORKS IN OPENSEARCH:
 * - Uses HNSW (Hierarchical Navigable Small World) algorithm
 * - Builds a graph structure for approximate nearest neighbor search
 * - Trade-off: slightly less accurate than brute-force, but MUCH faster
 * - Accuracy is configurable via ef_search parameter
 */
@Component
@ConditionalOnProperty(name = "rag.vector-store.type", havingValue = "opensearch")
public class OpenSearchVectorStore implements VectorStore {

    private static final Logger log = LoggerFactory.getLogger(OpenSearchVectorStore.class);

    private final OpenSearchClient client;
    private final String indexName;
    private final int dimensions;

    public OpenSearchVectorStore(
            OpenSearchClient client,
            @Value("${opensearch.index-name}") String indexName,
            @Value("${aws.bedrock.embedding.dimensions}") int dimensions) {
        this.client = client;
        this.indexName = indexName;
        this.dimensions = dimensions;
    }

    /**
     * Create the index with k-NN mapping on startup if it doesn't exist.
     */
    @PostConstruct
    public void initializeIndex() {
        try {
            boolean exists = client.indices().exists(
                    ExistsRequest.of(e -> e.index(indexName))
            ).value();

            if (!exists) {
                client.indices().create(CreateIndexRequest.of(c -> c
                        .index(indexName)
                        .settings(s -> s
                                .knn(true)
                                .numberOfShards("2")
                                .numberOfReplicas("1"))
                        .mappings(m -> m
                                .properties("embedding", p -> p
                                        .knnVector(k -> k.dimension(dimensions)))
                                .properties("content", p -> p
                                        .text(t -> t.analyzer("standard")))
                                .properties("source", p -> p.keyword(k -> k))
                                .properties("documentTitle", p -> p.keyword(k -> k))
                                .properties("section", p -> p.keyword(k -> k))
                                .properties("subsection", p -> p.keyword(k -> k))
                                .properties("version", p -> p.keyword(k -> k))
                                .properties("status", p -> p.keyword(k -> k))
                                .properties("documentType", p -> p.keyword(k -> k))
                                .properties("effectiveDate", p -> p.date(d -> d)))
                ));
                log.info("Created OpenSearch index '{}' with k-NN mapping ({} dimensions)",
                        indexName, dimensions);
            } else {
                log.info("OpenSearch index '{}' already exists", indexName);
            }
        } catch (IOException e) {
            log.error("Failed to initialize OpenSearch index: {}", e.getMessage(), e);
            throw new RuntimeException("OpenSearch index initialization failed", e);
        }
    }

    @Override
    public void store(DocumentChunk chunk) {
        storeAll(List.of(chunk));
    }

    /**
     * Bulk index chunks into OpenSearch.
     * 
     * WHY bulk?
     * - Single document indexing: 1 HTTP request per chunk (slow)
     * - Bulk indexing: 1 HTTP request for ALL chunks (fast)
     * - For 100 chunks: 100 requests vs 1 request
     * - OpenSearch recommends bulk for any batch > 1 document
     */
    @Override
    public void storeAll(List<DocumentChunk> chunks) {
        try {
            List<BulkOperation> operations = chunks.stream()
                    .map(chunk -> BulkOperation.of(op -> op
                            .index(IndexOperation.of(idx -> idx
                                    .index(indexName)
                                    .id(chunk.id())
                                    .document(toDocument(chunk))
                            ))
                    ))
                    .collect(Collectors.toList());

            BulkResponse response = client.bulk(BulkRequest.of(b -> b
                    .index(indexName)
                    .operations(operations)
            ));

            if (response.errors()) {
                log.error("Bulk indexing had errors: {}",
                        response.items().stream()
                                .filter(i -> i.error() != null)
                                .map(i -> i.error().reason())
                                .collect(Collectors.joining(", ")));
            } else {
                log.info("Bulk indexed {} chunks into '{}'", chunks.size(), indexName);
            }

            // Force refresh so documents are immediately searchable
            client.indices().refresh(r -> r.index(indexName));

        } catch (IOException e) {
            log.error("Failed to store chunks in OpenSearch: {}", e.getMessage(), e);
            throw new RuntimeException("OpenSearch bulk indexing failed", e);
        }
    }

    /**
     * k-NN vector search with metadata filtering.
     * 
     * The filter is applied BEFORE k-NN search (pre-filtering),
     * which is more efficient than post-filtering.
     */
    @Override
    public List<ScoredChunk> search(float[] queryEmbedding, int topK, double similarityThreshold) {
        return search(queryEmbedding, topK, similarityThreshold, Collections.emptyMap());
    }

    @Override
    public List<ScoredChunk> search(float[] queryEmbedding, int topK, double similarityThreshold,
                                    Map<String, String> metadataFilters) {
        try {
            SearchResponse<Map> response;

            if (metadataFilters.isEmpty()) {
                // Simple k-NN search without filters
                response = client.search(s -> s
                        .index(indexName)
                        .size(topK)
                        .query(q -> q
                                .knn(k -> k
                                        .field("embedding")
                                        .vector(queryEmbedding)
                                        .k(topK))),
                        Map.class);
            } else {
                // k-NN search with metadata filters using bool query
                List<Query> filterQueries = buildFilterQueries(metadataFilters);
                response = client.search(s -> s
                        .index(indexName)
                        .size(topK)
                        .query(q -> q
                                .bool(b -> b
                                        .must(m -> m
                                                .knn(k -> k
                                                        .field("embedding")
                                                        .vector(queryEmbedding)
                                                        .k(topK)))
                                        .filter(filterQueries))),
                        Map.class);
            }

            return response.hits().hits().stream()
                    .filter(hit -> hit.score() != null && hit.score() >= similarityThreshold)
                    .map(this::hitToScoredChunk)
                    .collect(Collectors.toList());

        } catch (IOException e) {
            log.error("OpenSearch search failed: {}", e.getMessage(), e);
            throw new RuntimeException("OpenSearch search failed", e);
        }
    }

    /**
     * HYBRID SEARCH — The killer feature of OpenSearch for RAG.
     * 
     * Combines:
     * 1. k-NN (vector similarity) — catches semantic matches
     * 2. BM25 (keyword matching) — catches exact term matches
     * 
     * Example: Query "Article 17 right to erasure"
     * - k-NN finds chunks about "data deletion" (semantic match)
     * - BM25 finds chunks containing exact text "Article 17" (keyword match)
     * - Combined: gets BOTH relevant results
     * 
     * @param vectorWeight 0.7 means 70% vector + 30% keyword (typical for compliance)
     */
    @Override
    public List<ScoredChunk> hybridSearch(float[] queryEmbedding, String queryText, int topK,
                                           double vectorWeight, Map<String, String> metadataFilters) {
        try {
            List<Query> filterQueries = buildFilterQueries(metadataFilters);
            double keywordBoost = (1.0 - vectorWeight) / vectorWeight;

            SearchResponse<Map> response;

            if (filterQueries.isEmpty()) {
                response = client.search(s -> s
                        .index(indexName)
                        .size(topK)
                        .query(q -> q
                                .bool(b -> b
                                        .should(sh -> sh
                                                .knn(k -> k
                                                        .field("embedding")
                                                        .vector(queryEmbedding)
                                                        .k(topK)))
                                        .should(sh -> sh
                                                .match(mt -> mt
                                                        .field("content")
                                                        .query(FieldValue.of(queryText))
                                                        .boost((float) keywordBoost))))),
                        Map.class);
            } else {
                response = client.search(s -> s
                        .index(indexName)
                        .size(topK)
                        .query(q -> q
                                .bool(b -> b
                                        .should(sh -> sh
                                                .knn(k -> k
                                                        .field("embedding")
                                                        .vector(queryEmbedding)
                                                        .k(topK)))
                                        .should(sh -> sh
                                                .match(mt -> mt
                                                        .field("content")
                                                        .query(FieldValue.of(queryText))
                                                        .boost((float) keywordBoost)))
                                        .filter(filterQueries))),
                        Map.class);
            }

            return response.hits().hits().stream()
                    .map(this::hitToScoredChunk)
                    .collect(Collectors.toList());

        } catch (IOException e) {
            log.error("OpenSearch hybrid search failed: {}", e.getMessage(), e);
            throw new RuntimeException("OpenSearch hybrid search failed", e);
        }
    }

    @Override
    public int size() {
        try {
            return (int) client.count(c -> c.index(indexName)).count();
        } catch (IOException e) {
            log.error("Failed to get document count: {}", e.getMessage(), e);
            return 0;
        }
    }

    @Override
    public void clear() {
        try {
            client.deleteByQuery(d -> d
                    .index(indexName)
                    .query(Query.of(q -> q.matchAll(m -> m)))
            );
            client.indices().refresh(r -> r.index(indexName));
            log.info("Cleared all documents from index '{}'", indexName);
        } catch (IOException e) {
            log.error("Failed to clear index: {}", e.getMessage(), e);
        }
    }

    // ==================== PRIVATE HELPERS ====================

    /**
     * Build filter queries from metadata map.
     */
    private List<Query> buildFilterQueries(Map<String, String> filters) {
        if (filters.isEmpty()) return Collections.emptyList();

        return filters.entrySet().stream()
                .map(entry -> Query.of(q -> q
                        .term(t -> t
                                .field(entry.getKey())
                                .value(FieldValue.of(entry.getValue())))))
                .collect(Collectors.toList());
    }

    /**
     * Convert a DocumentChunk to a Map for indexing.
     */
    private Map<String, Object> toDocument(DocumentChunk chunk) {
        Map<String, Object> doc = new HashMap<>();
        doc.put("embedding", chunk.embedding());
        doc.put("content", chunk.content());
        doc.put("source", chunk.metadata().source());
        doc.put("documentTitle", chunk.metadata().documentTitle());
        doc.put("section", chunk.metadata().section());
        doc.put("subsection", chunk.metadata().subsection());
        doc.put("version", chunk.metadata().version());
        doc.put("status", chunk.metadata().status());
        doc.put("documentType", chunk.metadata().documentType());
        doc.put("effectiveDate", chunk.metadata().effectiveDate() != null ?
                chunk.metadata().effectiveDate().toString() : null);
        return doc;
    }

    /**
     * Convert an OpenSearch hit back to a ScoredChunk.
     */
    @SuppressWarnings("unchecked")
    private ScoredChunk hitToScoredChunk(Hit<Map> hit) {
        Map<String, Object> source = hit.source();

        DocumentChunk.DocumentMetadata metadata = new DocumentChunk.DocumentMetadata(
                (String) source.getOrDefault("source", ""),
                (String) source.getOrDefault("documentTitle", ""),
                (String) source.getOrDefault("section", ""),
                (String) source.getOrDefault("subsection", ""),
                (String) source.getOrDefault("version", ""),
                source.get("effectiveDate") != null ?
                        Instant.parse((String) source.get("effectiveDate")) : null,
                (String) source.getOrDefault("status", ""),
                (String) source.getOrDefault("documentType", "")
        );

        // Note: we don't retrieve the embedding back (it's large and not needed for display)
        DocumentChunk chunk = new DocumentChunk(
                hit.id(),
                (String) source.getOrDefault("content", ""),
                null, // Don't load embedding back — saves memory
                metadata
        );

        return new ScoredChunk(chunk, hit.score() != null ? hit.score() : 0.0);
    }
}
