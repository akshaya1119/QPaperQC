package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record MasterContentBatchResponse(
        UUID batchId,
        String transactionId,
        UUID programId,
        String programName,
        UUID paperConfigId,
        String paperConfigCode,
        String paperType,
        long questionCount,
        OffsetDateTime transferredAt,
        String transferredBy
) {
}
