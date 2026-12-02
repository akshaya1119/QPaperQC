package com.qpaperqc.backend.web.dto;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Paper QC: every question in paper order, plus where question numbers are missing. */
public record PaperQcResponse(
        String transactionId,
        String manuscriptName,
        String programName,
        String subjectName,
        String code,
        UUID subjectId,
        String paperLanguage,
        boolean locked,
        int missingCount,
        Map<String, Integer> found,
        UUID lastPaperConfigId,
        List<Question> questions,
        List<Gap> gaps,
        List<String> reviewNotes,
        List<Misread> misreads,
        String lockReason,
        boolean unlockable,
        List<LanguageCheck> languageChecks
) {

    /** A question whose script disagrees with its language label — the person changes or keeps the label. */
    public record LanguageCheck(UUID questionId, String questionNumber, Integer pageNumber, String language,
                                String scriptLanguage) {
    }

    /** A question whose number looks misread — {@code suggestedNumber} is what it probably should be
     * (null when it can't be told); {@code note} says why. */
    public record Misread(UUID questionId, String language, String currentNumber, String suggestedNumber,
                          Integer pageNumber, String note) {
    }

    public record Question(UUID id, String questionNumber, String language, String layout, String printColumn,
                           Integer pageNumber, Integer groupNumber, String question, List<String> options,
                           List<String> optionLabels, String correctAnswer, boolean hasImage) {
    }

    /** Questions {@code fromNumber}–{@code toNumber} were not found; they belong {@code position}
     * (BEFORE / AFTER) the question {@code anchorQuestionId}. */
    public record Gap(int fromNumber, int toNumber, UUID anchorQuestionId, String position, String language,
                      String layout, Integer pageNumber, String printColumn) {
    }
}
