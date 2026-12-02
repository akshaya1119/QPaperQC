package com.qpaperqc.backend.web.dto;

public record IdmlImportQuestionPreview(
        String questionNumber,
        double renderedHeightPoints,
        boolean hasRealImage,
        boolean imagePlacedButNotEmbedded
) {
}
