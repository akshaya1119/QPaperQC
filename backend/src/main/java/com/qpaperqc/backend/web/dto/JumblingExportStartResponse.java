package com.qpaperqc.backend.web.dto;

import java.util.List;

/** One copy's failure doesn't abort the batch — {@code results} always has one entry per requested
 * copy, {@code success}/{@code error} telling you which ones actually landed on disk. */
public record JumblingExportStartResponse(
        String batchId,
        List<CopyExportResult> results
) {
    public record CopyExportResult(
            String copyId,
            int copyIndex,
            String filename,
            boolean success,
            String storagePath,
            String error
    ) {
    }
}
