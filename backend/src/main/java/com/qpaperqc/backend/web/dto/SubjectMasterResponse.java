package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record SubjectMasterResponse(
        UUID subjectId,
        String subjectName,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
