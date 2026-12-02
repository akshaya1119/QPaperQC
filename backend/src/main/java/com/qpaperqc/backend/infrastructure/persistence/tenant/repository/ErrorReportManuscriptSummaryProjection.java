package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import java.time.Instant;

/** One manuscript's summary row for the Error Report's manuscript list (shown when a search
 * matches more than one manuscript) — see {@link ErrorReportRowProjection} for why runExecutedAt
 * is {@code Instant} rather than {@code OffsetDateTime} here. */
public interface ErrorReportManuscriptSummaryProjection {

    String getTransactionId();

    String getProgramName();

    String getSubjectName();

    String getOriginalFileName();

    String getCode();

    Instant getRunExecutedAt();

    long getErrorCount();
}
