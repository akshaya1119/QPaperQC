package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ApiKeyResponse(
        UUID apiKeyId,
        String label,
        boolean active,
        OffsetDateTime createdAt
) {
}
