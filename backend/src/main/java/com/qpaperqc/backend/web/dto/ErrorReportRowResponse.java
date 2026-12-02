package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;

public record ErrorReportRowResponse(
        String transactionId,
        String programName,
        String subjectName,
        String manuscriptName,
        String code,
        OffsetDateTime runExecutedAt,
        String level, // DOCUMENT | QUESTION — derived from whether questionNumber is present
        String questionNumber,
        String language,
        String ruleName,
        String category,
        String severity,
        String description,
        String originalText, // the error's detected_text — the question/option text the suggestion replaces
        String suggestedCorrection,
        String status,
        Integer pageNumber
) {
}
