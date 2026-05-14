package com.compliance.rag.model;

import java.time.Instant;

/**
 * Represents a chunk of a document with its embedding and metadata.
 * 
 * WHY a record?
 * - Immutable by default (thread-safe, no accidental mutation)
 * - Auto-generates equals(), hashCode(), toString()
 * - Perfect for data carriers in a pipeline
 * 
 * WHY so much metadata?
 * - Citation accuracy: we need to know EXACTLY where this chunk came from
 * - Version control: which version of the document
 * - Filtering: search only "CURRENT" documents, or only "GDPR" source
 * - Audit trail: prove which sources were used for an answer
 */
public record DocumentChunk(
        String id,                    // Unique identifier for this chunk
        String content,               // The actual text content
        float[] embedding,            // Vector representation (1024 floats for Titan V2)
        DocumentMetadata metadata     // Rich metadata for filtering and citation
) {

    /**
     * Metadata attached to every chunk.
     * This is what makes our system citation-accurate and auditable.
     */
    public record DocumentMetadata(
            String source,            // e.g., "GDPR", "Internal Policy", "Audit Report"
            String documentTitle,     // e.g., "General Data Protection Regulation"
            String section,           // e.g., "Article 17"
            String subsection,        // e.g., "Section 1, Paragraph (a)"
            String version,           // e.g., "2024-amendment"
            Instant effectiveDate,    // When this version became active
            String status,            // "CURRENT", "SUPERSEDED", "DRAFT"
            String documentType       // "REGULATION", "POLICY", "AUDIT_FINDING"
    ) {}
}
