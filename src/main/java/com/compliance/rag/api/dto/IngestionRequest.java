package com.compliance.rag.api.dto;

/**
 * Request DTO for ingesting a document.
 */
public record IngestionRequest(
        String content,         // Raw text content of the document
        String source,          // e.g., "GDPR", "Internal Policy"
        String documentTitle,   // e.g., "General Data Protection Regulation"
        String documentType     // "REGULATION", "POLICY", "AUDIT_FINDING"
) {}
