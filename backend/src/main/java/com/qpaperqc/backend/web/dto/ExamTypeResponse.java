package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record ExamTypeResponse(
        UUID examTypeId,
        String examTypeName,
        Integer durationMinutes,
        String markingScheme,
        String negativeMarking,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
