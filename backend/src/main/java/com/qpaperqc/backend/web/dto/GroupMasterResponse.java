package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record GroupMasterResponse(
        UUID groupId,
        String groupName,
        String groupCode,
        String contact,
        String address,
        String logoUrl,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
