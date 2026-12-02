package com.qpaperqc.backend.web.dto;

import java.util.List;

/** {@code destinationSubfolder} applies to the whole batch; the rest are per-copy. {@code series}/
 * {@code header}/{@code footer} are captured now but not yet applied to the generated IDML's actual
 * content — their exact use will be refined later ("we will customize their name in future"). */
public record JumblingExportStartRequest(
        String destinationSubfolder,
        List<CopyExportInput> copies
) {
    public record CopyExportInput(
            int copyIndex,
            String filename,
            String series,
            String header,
            String footer
    ) {
    }
}
