package com.qpaperqc.backend.application.qc;

import java.util.UUID;

/**
 * One violation a {@link QcRuleProcessor} found. {@code questionId} is null for a document/
 * language-level violation (e.g. a wrong total question count) and set to the specific
 * {@code extracted_questions} row for a violation about one question (e.g. a duplicate serial
 * number) — {@code question_number} (text) isn't reliable as a sole identifier since a duplicate
 * is exactly the case where it's not unique. {@code relatedQuestionId} is the other occurrence
 * involved, for a duplicate.
 *
 * <p>No severity name here — severity is a property of the Error Rule Master catalog entry itself
 * (an Administrator sets it once, on the rule), and {@link com.qpaperqc.backend.application.ManuscriptQcService}
 * stamps every error persisted for a rule with that rule's severity. A processor never decides it.
 */
public record DetectedQcError(
        String questionNumber,
        UUID questionId,
        UUID relatedQuestionId,
        String language,
        String category,
        String detectedText,
        String suggestedCorrection,
        String description,
        String expectedValue,
        String actualValue,
        boolean lowerSeverity
) {

    /** {@code lowerSeverity} — saved one severity step below the rule's own (e.g. a Probable
     * Duplicate under the "Duplicate question" rule). Every other violation uses the rule's severity. */
    public DetectedQcError(String questionNumber, UUID questionId, UUID relatedQuestionId, String language,
                           String category, String detectedText, String suggestedCorrection, String description,
                           String expectedValue, String actualValue) {
        this(questionNumber, questionId, relatedQuestionId, language, category, detectedText,
                suggestedCorrection, description, expectedValue, actualValue, false);
    }

    /** A violation about the manuscript/language as a whole, not any one specific question. */
    public static DetectedQcError documentLevel(String language, String category,
                                                 String description, String expectedValue, String actualValue) {
        return new DetectedQcError(null, null, null, language, category,
                null, null, description, expectedValue, actualValue);
    }

    /** A violation attached to one specific extracted question (e.g. the one with the wrong starting number). */
    public static DetectedQcError forQuestion(String questionNumber, UUID questionId, String language,
                                               String category, String description,
                                               String expectedValue, String actualValue) {
        return new DetectedQcError(questionNumber, questionId, null, language, category,
                null, null, description, expectedValue, actualValue);
    }

    /** Two questions that look alike but whose options differ — reviewed like a duplicate, at a lower severity. */
    public static DetectedQcError probableDuplicate(String questionNumber, UUID questionId, UUID relatedQuestionId,
                                                    String language, String description) {
        return new DetectedQcError(questionNumber, questionId, relatedQuestionId, language, "PROBABLE_DUPLICATE",
                null, null, description, null, null, true);
    }

    /** A duplicate-serial-number violation — one row per occurrence, cross-referencing the other one. */
    public static DetectedQcError duplicate(String questionNumber, UUID questionId, UUID relatedQuestionId,
                                             String language, String description) {
        return new DetectedQcError(questionNumber, questionId, relatedQuestionId, language, "DUPLICATE",
                null, null, description, null, null, false);
    }
}
