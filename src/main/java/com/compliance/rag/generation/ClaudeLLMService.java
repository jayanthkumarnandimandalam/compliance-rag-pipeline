package com.compliance.rag.generation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import software.amazon.awssdk.core.SdkBytes;
import software.amazon.awssdk.services.bedrockruntime.BedrockRuntimeClient;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelRequest;
import software.amazon.awssdk.services.bedrockruntime.model.InvokeModelResponse;

/**
 * Claude LLM implementation via AWS Bedrock.
 * 
 * WHY Claude for compliance?
 * - Excellent at following instructions precisely (critical for "only answer from context")
 * - Good at structured output (citations in specific format)
 * - Low hallucination rate compared to other models
 * - Supports long context windows (200K tokens) for large regulatory documents
 * 
 * HOW IT WORKS:
 * 1. We build a prompt with system instructions + user question + retrieved context
 * 2. Send to Claude via Bedrock's InvokeModel API
 * 3. Claude generates an answer grounded in the provided context
 * 4. We extract the text response
 */
@Service
public class ClaudeLLMService implements LLMService {

    private static final Logger log = LoggerFactory.getLogger(ClaudeLLMService.class);

    private final BedrockRuntimeClient bedrockClient;
    private final ObjectMapper objectMapper;
    private final String modelId;
    private final int maxTokens;
    private final double temperature;

    public ClaudeLLMService(
            BedrockRuntimeClient bedrockClient,
            @Value("${aws.bedrock.llm.model-id}") String modelId,
            @Value("${aws.bedrock.llm.max-tokens}") int maxTokens,
            @Value("${aws.bedrock.llm.temperature}") double temperature) {
        this.bedrockClient = bedrockClient;
        this.objectMapper = new ObjectMapper();
        this.modelId = modelId;
        this.maxTokens = maxTokens;
        this.temperature = temperature;
    }

    @Override
    public String generate(String systemPrompt, String userMessage) {
        try {
            /*
             * Claude Messages API format (Bedrock):
             * {
             *   "anthropic_version": "bedrock-2023-05-31",
             *   "max_tokens": 2048,
             *   "temperature": 0.1,
             *   "system": "You are a compliance assistant...",
             *   "messages": [
             *     {"role": "user", "content": "..."}
             *   ]
             * }
             */
            ObjectNode requestBody = objectMapper.createObjectNode();
            requestBody.put("anthropic_version", "bedrock-2023-05-31");
            requestBody.put("max_tokens", maxTokens);
            requestBody.put("temperature", temperature);
            requestBody.put("system", systemPrompt);

            ArrayNode messages = requestBody.putArray("messages");
            ObjectNode userMsg = messages.addObject();
            userMsg.put("role", "user");
            userMsg.put("content", userMessage);

            String requestJson = objectMapper.writeValueAsString(requestBody);

            InvokeModelRequest request = InvokeModelRequest.builder()
                    .modelId(modelId)
                    .contentType("application/json")
                    .accept("application/json")
                    .body(SdkBytes.fromUtf8String(requestJson))
                    .build();

            InvokeModelResponse response = bedrockClient.invokeModel(request);

            /*
             * Claude response format:
             * {
             *   "content": [{"type": "text", "text": "..."}],
             *   "stop_reason": "end_turn",
             *   "usage": {"input_tokens": 100, "output_tokens": 50}
             * }
             */
            String responseJson = response.body().asUtf8String();
            JsonNode responseNode = objectMapper.readTree(responseJson);

            String generatedText = responseNode.get("content").get(0).get("text").asText();

            // Log token usage for cost tracking
            JsonNode usage = responseNode.get("usage");
            log.info("LLM generation complete: input_tokens={}, output_tokens={}",
                    usage.get("input_tokens").asInt(),
                    usage.get("output_tokens").asInt());

            return generatedText;

        } catch (Exception e) {
            log.error("LLM generation failed: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to generate LLM response", e);
        }
    }
}
