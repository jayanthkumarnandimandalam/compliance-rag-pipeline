package com.compliance.rag.embedding;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
 * Amazon Titan Text Embeddings V2 implementation.
 * 
 * Active in: dev profile (default)
 * 
 * HOW IT WORKS:
 * 1. We send text to Bedrock's InvokeModel API
 * 2. Titan converts text → 1024-dimensional vector
 * 3. We get back a float array representing the "meaning" of the text
 * 
 * IMPORTANT: Titan V2 does NOT distinguish between document and query embeddings.
 * Both methods call the same underlying API. This is different from Cohere.
 */
@Service
@Profile("!prod")
public class TitanEmbeddingService implements EmbeddingService {

    private static final Logger log = LoggerFactory.getLogger(TitanEmbeddingService.class);

    private final BedrockRuntimeClient bedrockClient;
    private final ObjectMapper objectMapper;
    private final String modelId;
    private final int dimensions;
    private final boolean normalize;

    public TitanEmbeddingService(
            BedrockRuntimeClient bedrockClient,
            @Value("${aws.bedrock.embedding.model-id}") String modelId,
            @Value("${aws.bedrock.embedding.dimensions}") int dimensions,
            @Value("${aws.bedrock.embedding.normalize}") boolean normalize) {
        this.bedrockClient = bedrockClient;
        this.objectMapper = new ObjectMapper();
        this.modelId = modelId;
        this.dimensions = dimensions;
        this.normalize = normalize;
    }

    @Override
    public float[] embedDocument(String text) {
        return embed(text);
    }

    @Override
    public float[] embedQuery(String query) {
        // Titan V2 doesn't differentiate — same call for both
        return embed(query);
    }

    @Override
    public List<float[]> embedDocuments(List<String> texts) {
        // Titan V2 doesn't support batch in a single call,
        // so we call individually. In production, you'd parallelize this.
        List<float[]> embeddings = new ArrayList<>();
        for (String text : texts) {
            embeddings.add(embed(text));
        }
        return embeddings;
    }

    @Override
    public int getDimensions() {
        return dimensions;
    }

    /**
     * Core embedding logic — calls AWS Bedrock.
     * 
     * Request format for Titan V2:
     * {
     *   "inputText": "your text here",
     *   "dimensions": 1024,
     *   "normalize": true
     * }
     * 
     * Response format:
     * {
     *   "embedding": [0.023, -0.041, 0.089, ..., 0.012],
     *   "inputTextTokenCount": 15
     * }
     */
    private float[] embed(String text) {
        try {
            // Build the request body
            ObjectNode requestBody = objectMapper.createObjectNode();
            requestBody.put("inputText", text);
            requestBody.put("dimensions", dimensions);
            requestBody.put("normalize", normalize);

            String requestJson = objectMapper.writeValueAsString(requestBody);

            // Call Bedrock
            InvokeModelRequest request = InvokeModelRequest.builder()
                    .modelId(modelId)
                    .contentType("application/json")
                    .accept("application/json")
                    .body(SdkBytes.fromUtf8String(requestJson))
                    .build();

            InvokeModelResponse response = bedrockClient.invokeModel(request);

            // Parse the response
            String responseJson = response.body().asUtf8String();
            JsonNode responseNode = objectMapper.readTree(responseJson);
            JsonNode embeddingNode = responseNode.get("embedding");

            // Convert JSON array to float array
            float[] embedding = new float[embeddingNode.size()];
            for (int i = 0; i < embeddingNode.size(); i++) {
                embedding[i] = (float) embeddingNode.get(i).asDouble();
            }

            log.debug("Embedded text ({} tokens) → {} dimensions",
                    responseNode.get("inputTextTokenCount").asInt(), embedding.length);

            return embedding;

        } catch (Exception e) {
            log.error("Failed to embed text: {}", e.getMessage(), e);
            throw new EmbeddingException("Failed to generate embedding", e);
        }
    }
}
