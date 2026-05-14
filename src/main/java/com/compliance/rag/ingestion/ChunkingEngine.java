package com.compliance.rag.ingestion;

import com.compliance.rag.config.RagConfig;
import com.compliance.rag.model.DocumentChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Legal-aware chunking engine.
 * 
 * WHY NOT just split every 500 tokens?
 * - Legal documents have STRUCTURE: Articles, Sections, Paragraphs
 * - Splitting mid-article destroys legal meaning
 * - "Article 17(1)(a)" is ONE logical unit — splitting it is wrong
 * - Cross-references ("as defined in Article 4(1)") must stay with their context
 * 
 * OUR STRATEGY:
 * 1. First, try to split on Article boundaries (highest priority)
 * 2. If an article is too long, split on paragraph boundaries
 * 3. If a paragraph is too long, split on sentence boundaries
 * 4. Add overlap so context isn't lost at boundaries
 * 5. Attach metadata (article number, section) to each chunk
 * 
 * This is called "Recursive Chunking with Structure Awareness"
 */
@Component
public class ChunkingEngine {

    private static final Logger log = LoggerFactory.getLogger(ChunkingEngine.class);

    // Regex patterns for detecting legal document structure
    private static final Pattern ARTICLE_PATTERN = Pattern.compile(
            "(?m)^\\s*Article\\s+(\\d+)\\s*[.:\\-]?\\s*(.*)$");
    private static final Pattern SECTION_PATTERN = Pattern.compile(
            "(?m)^\\s*(\\d+)\\.\\s+(.*)$");
    private static final Pattern PARAGRAPH_PATTERN = Pattern.compile(
            "(?m)^\\s*\\(([a-z0-9]+)\\)\\s+(.*)$");

    private final RagConfig ragConfig;

    public ChunkingEngine(RagConfig ragConfig) {
        this.ragConfig = ragConfig;
    }

    /**
     * Chunk a legal document with structure awareness.
     * 
     * @param rawText The full document text
     * @param source Source identifier (e.g., "GDPR")
     * @param documentTitle Title of the document
     * @param documentType Type (REGULATION, POLICY, etc.)
     * @return List of chunks with metadata
     */
    public List<DocumentChunk> chunk(String rawText, String source, String documentTitle, String documentType) {
        List<DocumentChunk> chunks = new ArrayList<>();
        int maxSize = ragConfig.getChunking().getMaxChunkSize();
        int overlap = ragConfig.getChunking().getOverlap();

        // Step 1: Try to split by articles
        List<ArticleSection> articles = splitByArticles(rawText);

        if (articles.isEmpty()) {
            // No article structure found — fall back to paragraph-based chunking
            log.info("No article structure detected, using paragraph-based chunking");
            chunks.addAll(chunkByParagraphs(rawText, maxSize, overlap, source, documentTitle, documentType));
        } else {
            // Process each article
            for (ArticleSection article : articles) {
                if (article.content().length() <= maxSize) {
                    // Article fits in one chunk — perfect
                    chunks.add(createChunk(article.content(), source, documentTitle,
                            "Article " + article.number(), "", documentType));
                } else {
                    // Article too long — split by paragraphs within it
                    List<DocumentChunk> subChunks = chunkByParagraphs(
                            article.content(), maxSize, overlap, source, documentTitle, documentType);
                    // Update section metadata for sub-chunks
                    for (int i = 0; i < subChunks.size(); i++) {
                        DocumentChunk original = subChunks.get(i);
                        DocumentChunk updated = new DocumentChunk(
                                original.id(),
                                original.content(),
                                original.embedding(),
                                new DocumentChunk.DocumentMetadata(
                                        source, documentTitle,
                                        "Article " + article.number(),
                                        "Part " + (i + 1),
                                        original.metadata().version(),
                                        original.metadata().effectiveDate(),
                                        original.metadata().status(),
                                        documentType
                                )
                        );
                        chunks.add(updated);
                    }
                }
            }
        }

        log.info("Chunked document '{}' into {} chunks", documentTitle, chunks.size());
        return chunks;
    }

    /**
     * Split text into article sections using regex.
     */
    private List<ArticleSection> splitByArticles(String text) {
        List<ArticleSection> articles = new ArrayList<>();
        Matcher matcher = ARTICLE_PATTERN.matcher(text);

        List<int[]> positions = new ArrayList<>();
        List<String> numbers = new ArrayList<>();
        List<String> titles = new ArrayList<>();

        while (matcher.find()) {
            positions.add(new int[]{matcher.start(), matcher.end()});
            numbers.add(matcher.group(1));
            titles.add(matcher.group(2).trim());
        }

        for (int i = 0; i < positions.size(); i++) {
            int start = positions.get(i)[0];
            int end = (i + 1 < positions.size()) ? positions.get(i + 1)[0] : text.length();
            String content = text.substring(start, end).trim();
            articles.add(new ArticleSection(numbers.get(i), titles.get(i), content));
        }

        return articles;
    }

    /**
     * Fallback: chunk by paragraphs with overlap.
     * Used when no article structure is detected, or when an article is too long.
     */
    private List<DocumentChunk> chunkByParagraphs(String text, int maxSize, int overlap,
                                                   String source, String documentTitle, String documentType) {
        List<DocumentChunk> chunks = new ArrayList<>();
        String[] paragraphs = text.split("\\n\\n+");

        StringBuilder currentChunk = new StringBuilder();

        for (String paragraph : paragraphs) {
            if (currentChunk.length() + paragraph.length() > maxSize && currentChunk.length() > 0) {
                // Current chunk is full — save it
                chunks.add(createChunk(currentChunk.toString().trim(), source, documentTitle, "", "", documentType));

                // Start new chunk with overlap from the end of the previous chunk
                String overlapText = getOverlapText(currentChunk.toString(), overlap);
                currentChunk = new StringBuilder(overlapText);
            }
            currentChunk.append(paragraph).append("\n\n");
        }

        // Don't forget the last chunk
        if (currentChunk.length() > 0) {
            chunks.add(createChunk(currentChunk.toString().trim(), source, documentTitle, "", "", documentType));
        }

        return chunks;
    }

    /**
     * Get the last N characters from text for overlap.
     * Tries to break at a sentence boundary.
     */
    private String getOverlapText(String text, int overlapSize) {
        if (text.length() <= overlapSize) return text;
        String tail = text.substring(text.length() - overlapSize);
        // Try to start at a sentence boundary
        int sentenceStart = tail.indexOf(". ");
        if (sentenceStart > 0 && sentenceStart < tail.length() / 2) {
            return tail.substring(sentenceStart + 2);
        }
        return tail;
    }

    /**
     * Create a DocumentChunk with metadata (embedding will be added later).
     */
    private DocumentChunk createChunk(String content, String source, String documentTitle,
                                       String section, String subsection, String documentType) {
        return new DocumentChunk(
                UUID.randomUUID().toString(),
                content,
                null, // Embedding will be set by the ingestion pipeline after this step
                new DocumentChunk.DocumentMetadata(
                        source,
                        documentTitle,
                        section,
                        subsection,
                        "1.0",
                        Instant.now(),
                        "CURRENT",
                        documentType
                )
        );
    }

    private record ArticleSection(String number, String title, String content) {}
}
