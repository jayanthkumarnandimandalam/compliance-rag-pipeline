package com.compliance.rag.api.dto;

import com.compliance.rag.model.QueryResult;

import java.util.List;

/**
 * Response DTO returned to the client.
 * 
 * Separates internal model (QueryResult) from API contract.
 * WHY? Internal model might change without breaking the API.
 */
public record QueryResponse(
        String queryId,
        String answer,
        List<CitationDto> citations,
        double confidenceScore,
        String confidenceLevel,
        int sourcesUsed
) {

    public record CitationDto(
            String claim,
            String source,
            String documentVersion
    ) {}

    /**
     * Factory method to convert internal model to API response.
     */
    public static QueryResponse from(QueryResult result) {
        List<CitationDto> citationDtos = result.citations().stream()
                .map(c -> new CitationDto(c.claim(), c.source(), c.documentVersion()))
                .toList();

        return new QueryResponse(
                result.queryId(),
                result.answer(),
                citationDtos,
                result.confidenceScore(),
                result.confidenceLevel(),
                result.retrievedChunks().size()
        );
    }
}
