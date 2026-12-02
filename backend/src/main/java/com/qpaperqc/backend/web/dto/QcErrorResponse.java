package com.qpaperqc.backend.web.dto;

import java.util.UUID;

public record QcErrorResponse(
        UUID errorId,
        UUID ruleId,
        String ruleName,
        String questionNumber,
        UUID questionId,
        UUID relatedQuestionId,
        String language,
        String category,
        String severity,
        String detectedText,
        String suggestedCorrection,
        String description,
        String expectedValue,
        String actualValue,
        String status
) {
}
