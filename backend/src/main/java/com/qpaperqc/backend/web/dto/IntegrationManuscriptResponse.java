package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;

public record IntegrationManuscriptResponse(
        String transactionId,
        String status,
        OffsetDateTime receivedAt
) {
}
