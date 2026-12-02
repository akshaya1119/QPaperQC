package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.List;

public record ExtractionResultResponse(
        String fileName,
        String language,
        int questionCount,
        OffsetDateTime createdAt,
        List<ExtractedQuestionResponse> questions,
        List<QuestionGroupResponse> groups,
        List<String> reviewNotes // post-extraction consistency findings for a person to check
) {
}
