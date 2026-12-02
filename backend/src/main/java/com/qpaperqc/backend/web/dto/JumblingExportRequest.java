package com.qpaperqc.backend.web.dto;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;

/**
 * Renders exactly what the Question Jumbling screen currently has on screen — the Copy Number /
 * Question Number filters are both client-side, so the frontend hands over the already-filtered
 * rows rather than the backend re-deriving the same filtering a second time (same convention as
 * {@link ErrorReportExportRequest}).
 */
public record JumblingExportRequest(
        @NotNull String manuscriptName,
        @NotEmpty List<Row> rows
) {
    /** One row of the flattened Question/Options mapping table: a "question row" has a blank
     * {@code optionNumberInCopy}/{@code optionInMaster}; each option then gets its own row below it. */
    public record Row(
            int copyNumber,
            String pageNumberInCopy,
            String positionInCopy,
            String optionNumberInCopy,
            String pageNumberInMaster,
            String questionNumberInMaster,
            String optionInMaster
    ) {
    }
}
