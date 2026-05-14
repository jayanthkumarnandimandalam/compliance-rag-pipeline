package com.compliance.rag.embedding;

/**
 * Custom exception for embedding failures.
 * 
 * WHY a custom exception?
 * - Distinguishes embedding failures from other errors
 * - Circuit breaker can specifically watch for this exception type
 * - Allows the API layer to return appropriate HTTP status codes
 */
public class EmbeddingException extends RuntimeException {

    public EmbeddingException(String message, Throwable cause) {
        super(message, cause);
    }

    public EmbeddingException(String message) {
        super(message);
    }
}
