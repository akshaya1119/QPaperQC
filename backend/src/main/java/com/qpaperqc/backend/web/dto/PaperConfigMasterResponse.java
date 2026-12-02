package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record PaperConfigMasterResponse(
        UUID paperConfigId,
        String code,
        String configName,
        Integer numberOfQuestions,
        Integer numberOfOptions,
        String paperType,
        String field1,
        String field2,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {
}
