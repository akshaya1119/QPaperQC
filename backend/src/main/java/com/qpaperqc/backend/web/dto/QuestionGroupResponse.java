package com.qpaperqc.backend.web.dto;

/** One language's copy of a question group (G{groupNumber}); its questions carry the same groupNumber. */
public record QuestionGroupResponse(
        int groupNumber,
        String language,
        String kind,
        String heading,
        String passageText,
        Integer pageNumber,
        boolean hasImage
) {
}
