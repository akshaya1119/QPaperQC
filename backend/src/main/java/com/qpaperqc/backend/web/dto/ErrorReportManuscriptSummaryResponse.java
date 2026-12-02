package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.List;

public record ErrorReportManuscriptSummaryResponse(
        String transactionId,
        String programName,
        String subjectName,
        String manuscriptName,
        String code,
        OffsetDateTime runExecutedAt,
        long errorCount,
        List<SeverityCountResponse> severityBreakdown
) {
    public record SeverityCountResponse(String severity, long count) {
    }
}
