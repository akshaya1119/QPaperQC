package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record PinnedOptionMasterResponse(
        UUID pinnedOptionId,
        String optionText,
        String position,
        String language,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
