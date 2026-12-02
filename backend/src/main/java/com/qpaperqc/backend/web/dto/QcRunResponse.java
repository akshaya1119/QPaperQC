package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record QcRunResponse(
        UUID runId,
        String transactionId,
        String executedBy,
        OffsetDateTime executedAt,
        UUID paperConfigId,
        String paperConfigCode,
        String paperConfigName,
        List<QcRunRuleResponse> rules,
        List<QcErrorResponse> errors
) {
}
