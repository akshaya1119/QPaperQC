package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;

public record JumblingAnswerKeyUploadResponse(
        int questionCount,
        String uploadedBy,
        OffsetDateTime uploadedAt
) {
}
