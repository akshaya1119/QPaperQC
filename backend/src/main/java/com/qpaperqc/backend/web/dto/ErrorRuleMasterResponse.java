package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ErrorRuleMasterResponse(
        UUID ruleId,
        String ruleName,
        String description,
        UUID severityId,
        String severityName,
        Integer severityRank,
        Integer displayOrder,
        boolean requiresParameter,
        boolean supportsVisualVerification,
        String howItWorks, // plain-language explanation from the rule's code — null if no processor is wired
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
