package com.compliance.rag.api.dto;

/**
 * Request DTO for asking a compliance question.
 */
public record QueryRequest(
        String question,    // The user's compliance question
        String userId       // Who is asking (for audit trail)
) {}
