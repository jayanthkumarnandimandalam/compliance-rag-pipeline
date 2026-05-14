package com.compliance.rag.ingestion;

import java.util.List;

/**
 * Factory Pattern interface for loading documents from different sources.
 * 
 * WHY Factory Pattern?
 * - GDPR comes as PDF → PdfDocumentLoader
 * - Internal policies might be Markdown → MarkdownDocumentLoader
 * - Audit reports might be JSON → JsonDocumentLoader
 * - Same pipeline, different loaders — polymorphism at work
 */
public interface DocumentLoader {

    /**
     * Load and extract text content from a document.
     * 
     * @param source Path to the document or URL
     * @return List of raw text sections extracted from the document
     */
    List<RawDocument> load(String source);

    /**
     * Check if this loader can handle the given source.
     */
    boolean supports(String source);

    /**
     * Represents raw extracted text before chunking.
     */
    record RawDocument(
            String content,       // The extracted text
            String sourcePath,    // Where it came from
            String title,         // Document title
            String documentType   // "REGULATION", "POLICY", etc.
    ) {}
}
