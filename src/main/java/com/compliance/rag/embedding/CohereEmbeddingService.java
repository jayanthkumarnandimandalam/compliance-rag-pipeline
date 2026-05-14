package com.compliance.rag.embedding;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelRequest;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelResponse;

import java.util.ArrayList;
import java.util.List;

/**
 * Cohere Embed v3/v4 implementation for production.
 * 
 * Active in: prod profile
 * 
 * KEY DIFFERENCE FROM TITAN:
 * Cohere uses "input_type" to distinguish between:
 * - "search_document" → when embedding chunks for storage
 * - "search_query" → when embedding user questions for retrieval
 * 
 * This gives ~5-10% better retrieval accuracy because the model
 * optimizes vectors differently for documents vs queries.
 */
@Service
@Profile("prod")
public class CohereEmbeddingService implements EmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(CohereEmbeddingService.class);

    private final BedrockRuntimeClient bedrockClient;
    private final ObjectMapper objectMapper;
    private final String modelId;
    private final int dimensions;

    public CohereEmbeddingService(
            BedrockRuntimeClient bedrockClient,
            @Value("${aws.bedrock.embedding.model-id}") String modelId,
            @Value("${aws.bedrock.embedding.dimensions}") int dimensions) {
        this.bedrockClient = bedrockClient;
        this.objectMapper = new ObjectMapper();
        this.modelId = modelId;
        this.dimensions = dimensions;
    }

    @Override
    public float[] embedDocument(String text) {
        return embed(List.of(text), "search_document").get(0);
    }

    @Override
    public float[] embedQuery(String query) {
        return embed(List.of(query), "search_query").get(0);
    }

    @Override
    public List<float[]> embedDocuments(List<String> texts) {
        // Cohere supports batch embedding natively — much more efficient
        return embed(texts, "search_document");
    }

    @Override
    public int getDimensions() {
        return dimensions;
    }

    /**
     * Cohere request format:
     * {
     *   "texts": ["text1", "text2"],
     *   "input_type": "search_document" | "search_query",
     *   "truncate": "END"
     * }
     * 
     * Response format:
     * {
     *   "embeddings": [[0.1, 0.2, ...], [0.3, 0.4, ...]],
     *   "id": "...",
     *   "texts": ["text1", "text2"]
     * }
     */
    private List<float[]> embed(List<String> texts, String inputType) {
        try {
            ObjectNode requestBody = objectMapper.createObjectNode();
            ArrayNode textsArray = requestBody.putArray("texts");
            texts.forEach(textsArray::add);
            requestBody.put("input_type", inputType);
            requestBody.put("truncate", "END");

            String requestJson = objectMapper.writeValueAsString(requestBody);

            InvokeModelRequest request = InvokeModelRequest.builder()
                    .modelId(modelId)
                    .contentType("application/json")
                    .accept("application/json")
                    .body(SdkBytes.fromUtf8String(requestJson))
                    .build();

            InvokeModelResponse response = bedrockClient.invokeModel(request);

            String responseJson = response.body().asUtf8String();
            JsonNode responseNode = objectMapper.readTree(responseJson);
            JsonNode embeddingsNode = responseNode.get("embeddings");

            List<float[]> results = new ArrayList<>();
            for (JsonNode embeddingArray : embeddingsNode) {
                float[] embedding = new float[embeddingArray.size()];
                for (int i = 0; i < embeddingArray.size(); i++) {
                    embedding[i] = (float) embeddingArray.get(i).asDouble();
                }
                results.add(embedding);
            }

            log.debug("Embedded {} texts with input_type={}", texts.size(), inputType);
            return results;

        } catch (Exception e) {
            log.error("Cohere embedding failed: {}", e.getMessage(), e);
            throw new EmbeddingException("Failed to generate Cohere embedding", e);
        }
    }
}
