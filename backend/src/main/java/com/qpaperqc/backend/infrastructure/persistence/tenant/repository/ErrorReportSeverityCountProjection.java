package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

/** One (manuscript, severity) count — merged into {@link ErrorReportManuscriptSummaryProjection}
 * rows server-side rather than computed in one combined SQL query, to avoid another
 * jsonb/projection-deserialization edge case like the Instant-vs-OffsetDateTime one already hit
 * on {@link ErrorReportRowProjection}. Two simple queries merged in Java is easier to get right. */
public interface ErrorReportSeverityCountProjection {

    String getTransactionId();

    String getSeverity();

    long getCount();
}
