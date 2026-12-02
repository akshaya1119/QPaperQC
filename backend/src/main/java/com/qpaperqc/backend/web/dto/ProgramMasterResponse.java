package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ProgramMasterResponse(
        UUID programId,
        String programCode,
        String programName,
        UUID groupId,
        String groupName,
        UUID sessionId,
        String sessionName,
        UUID examTypeId,
        String examTypeName,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
