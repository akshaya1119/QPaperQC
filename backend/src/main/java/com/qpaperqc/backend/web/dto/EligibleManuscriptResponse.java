package com.qpaperqc.backend.web.dto;

public record EligibleManuscriptResponse(
        String transactionId,
        String groupName,
        String code,
        String manuscriptName,
        String subjectName, // decides which rules apply, e.g. no Relevant Questions for "Multiple"
        String errorProcessingStatus, // PENDING | PARTIAL | DONE
        int rulesCheckedCount,
        int totalRulesCount
) {
}
