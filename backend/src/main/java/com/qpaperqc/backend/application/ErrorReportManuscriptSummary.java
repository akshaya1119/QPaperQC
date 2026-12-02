package com.qpaperqc.backend.application;

import java.time.Instant;
import java.util.List;

/** One manuscript's row in the Error Report's manuscript list, with its severity breakdown merged
 * in from a separate aggregate query — see {@link ErrorReportService}. */
public record ErrorReportManuscriptSummary(
        String transactionId,
        String programName,
        String subjectName,
        String manuscriptName,
        String code,
        Instant runExecutedAt,
        long errorCount,
        List<SeverityCount> severityBreakdown
) {
    public record SeverityCount(String severity, long count) {
    }
}
