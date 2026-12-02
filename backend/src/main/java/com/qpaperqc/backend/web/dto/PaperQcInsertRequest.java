package com.qpaperqc.backend.web.dto;

import java.util.List;
import java.util.UUID;

/** Questions typed in on Paper QC, each placed BEFORE or AFTER an existing question. A translated
 * pair is sent as two copies (one per language) with the same number. */
public record PaperQcInsertRequest(List<Insertion> insertions, UUID paperConfigId) {

    public record Insertion(UUID anchorQuestionId, String position, List<Copy> copies) {
    }

    public record Copy(String questionNumber, String language, String layout, String printColumn, Integer pageNumber,
                       String question, List<String> options, String correctAnswer) {
    }
}
