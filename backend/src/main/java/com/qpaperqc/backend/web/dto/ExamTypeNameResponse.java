package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ExamTypeNameResponse(
        UUID examTypeNameId,
        String name,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
