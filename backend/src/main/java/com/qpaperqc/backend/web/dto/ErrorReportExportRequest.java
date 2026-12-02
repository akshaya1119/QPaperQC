package com.qpaperqc.backend.web.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * Renders exactly what the Error Report screen currently has on screen for one manuscript — the
 * frontend already has the filtered rows and chosen columns in hand (rule filter + column
 * visibility are both client-side), so the backend's job here is purely to render, not to
 * re-derive the same filtering logic a second time.
 */
public record ErrorReportExportRequest(
        @NotNull String manuscriptName,
        List<String> columns,
        @NotEmpty List<Row> rows
) {
    public record Row(
            String level,
            String questionNumber,
            String language,
            String ruleName,
            String category,
            String severity,
            String description,
            String originalText,
            String suggestedCorrection,
            String status
    ) {
    }
}
