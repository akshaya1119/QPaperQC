package com.qpaperqc.backend.web.dto;

import java.util.List;

public record JumblingKeyGenerateRequest(
        String destinationSubfolder,
        List<CopyKeyInput> copies
) {
    public record CopyKeyInput(
            int copyIndex,
            String filename
    ) {
    }
}
