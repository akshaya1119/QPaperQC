package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;

public record JumblingAnswerKeyStatusResponse(
        boolean uploaded,
        int questionCount,
        String uploadedBy,
        OffsetDateTime uploadedAt
) {
}
