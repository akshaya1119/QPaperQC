package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record TransactionLogResponse(
        UUID id,
        String entityType,
        String recordId,
        String changeType,
        String beforeData,
        String afterData,
        String changedByUsername,
        OffsetDateTime changedAt) {
}
