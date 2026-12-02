package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record QcRunProgressResponse(
        UUID runId,
        String status,
        OffsetDateTime startedAt,
        List<CompletedRuleResponse> completedRules,
        List<String> allRuleNames,
        String currentRuleName,
        String currentPhase,
        Long totalDurationMs,
        String errorMessage
) {
    public record CompletedRuleResponse(String ruleName, long durationMs, int errorCount) {
    }
}
