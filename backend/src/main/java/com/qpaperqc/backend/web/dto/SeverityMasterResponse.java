package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record SeverityMasterResponse(
        UUID severityId,
        String severityName,
        int rank,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
