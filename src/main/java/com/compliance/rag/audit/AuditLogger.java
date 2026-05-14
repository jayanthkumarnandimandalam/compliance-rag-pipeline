package com.compliance.rag.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Audit logger — records every Q&A interaction.
 * 
 * Observer Pattern: The pipeline notifies the audit logger after each interaction,
 * without the pipeline being coupled to HOW auditing is done.
 * 
 * CURRENT: In-memory storage (for learning)
 * PRODUCTION: Would write to:
 * - DynamoDB (for fast queries)
 * - S3 (for long-term archival)
 * - CloudWatch Logs (for monitoring)
 * - Or a dedicated audit database with immutable records
 */
@Component
public class AuditLogger {

    private static final Logger log = LoggerFactory.getLogger(AuditLogger.class);

    private final List<AuditEntry> auditLog = new CopyOnWriteArrayList<>();

    /**
     * Log an audit entry.
     */
    public void log(AuditEntry entry) {
        auditLog.add(entry);
        log.info("AUDIT | queryId={} | user={} | question='{}' | sources={} | confidence={}",
                entry.queryId(),
                entry.userId(),
                truncate(entry.question(), 50),
                entry.retrievedSources(),
                entry.confidenceScore());
    }

    /**
     * Get all audit entries (for admin/reporting).
     */
    public List<AuditEntry> getAll() {
        return Collections.unmodifiableList(auditLog);
    }

    /**
     * Get audit entries for a specific user.
     */
    public List<AuditEntry> getByUser(String userId) {
        return auditLog.stream()
                .filter(e -> e.userId().equals(userId))
                .toList();
    }

    /**
     * Get a specific audit entry by query ID.
     */
    public AuditEntry getByQueryId(String queryId) {
        return auditLog.stream()
                .filter(e -> e.queryId().equals(queryId))
                .findFirst()
                .orElse(null);
    }

    public int size() {
        return auditLog.size();
    }

    private String truncate(String text, int maxLength) {
        return text.length() > maxLength ? text.substring(0, maxLength) + "..." : text;
    }
}
