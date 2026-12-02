package com.qpaperqc.backend.web.dto;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

public record ManuscriptProcessingResponse(
        String transactionId,
        UUID programId,
        String programName,
        UUID subjectId,
        String subjectName,
        String code,
        LocalDate processingDate,
        String language,
        boolean imageCaptureEnabled,
        boolean sectionedPaper,
        String field1,
        String field2,
        String field3,
        String field4,
        String field5,
        String originalFileName,
        String status,
        String failureReason,
        Integer totalChunks,
        int completedChunks,
        Integer totalPages,
        int pagesProcessed,
        int questionsFound,
        String uploadedBy,
        int priority,
        String prioritizedBy,
        OffsetDateTime prioritizedAt,
        String processingStartedBy,
        OffsetDateTime processingStartedAt,
        OffsetDateTime createdAt,
        boolean previewConfirmed,
        String previewConfirmedBy,
        OffsetDateTime previewConfirmedAt
) {
}
