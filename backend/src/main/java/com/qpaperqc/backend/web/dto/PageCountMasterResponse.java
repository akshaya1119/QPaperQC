package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record PageCountMasterResponse(
        UUID id,
        Integer numberOfQuestions,
        String paperType,
        Integer expectedPages,
        Integer questionsPerPage,
        String templateFilePathOneRow,
        String templateFilePathTwoRow,
        String pagePattern,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
