package com.qpaperqc.backend.web.dto;

import java.util.List;
import java.util.UUID;

public record ExtractedQuestionResponse(
        UUID id,
        String questionNumber,
        String language,
        String question,
        List<String> options,
        String correctAnswer,
        Integer pageNumber,
        boolean hasImage,
        Integer groupNumber, // null = standalone question
        String layout,       // PAIRED / SINGLE on a bilingual paper, else null
        String printColumn   // LEFT / RIGHT — the printed column it starts in, else null
) {
}
