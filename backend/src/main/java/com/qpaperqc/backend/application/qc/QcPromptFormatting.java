package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;

import java.util.List;

/** Renders extracted questions into the plain-text blocks the LLM-based QC rule prompts embed. */
final class QcPromptFormatting {

    private QcPromptFormatting() {
    }

    /** Note embedded in every prompt that uses these blocks, spelling out the exact echo-back format. */
    static final String QUESTION_KEY_INSTRUCTION =
            "Each question below starts with a reference key in square brackets, like [S12], followed by "
            + "its printed question number, like Q10. Printed numbers were read from handwriting and can be "
            + "wrong or repeated; the key is unique. Whenever you report which question a finding is about, "
            + "copy its key exactly — the letter S followed by digits, like S12 — never the printed number. "
            + "In any description or reason you write, refer to a question by its printed number, never by its key. "
            + QcPromptFormatting.FORMATTING_NOTE;

    /**
     * The text was transcribed from a scanned page: underlining is marked as <u>…</u> where it was
     * captured, and any other formatting may be lost. A question about "the underlined word" must
     * never be called meaningless or wrong just because the underline didn't survive transcription
     * — a review note covers that case instead (ExtractionConsistencyCheck#checkUnderlining).
     */
    static final String FORMATTING_NOTE =
            "Text wrapped in <u>...</u> was UNDERLINED on the printed paper; the tags are not part of the "
            + "wording. Formatting such as underlining, bold or italics may have been lost when the paper "
            + "was transcribed — never report a question as meaningless, incomplete or wrong merely because a "
            + "word it calls underlined, bold or highlighted is not marked. Mathematical marks such as a bar "
            + "over repeating digits (\\overline) can also be lost or misplaced in transcription, so options that "
            + "look identical or nearly identical are not by themselves a reason to call a question meaningless.";

    /** Question text plus lettered options and the recorded correct answer, if any. */
    static String formatWithOptions(List<ExtractedQuestion> questions, QcQuestionKeys keys) {
        StringBuilder sb = new StringBuilder();
        for (ExtractedQuestion q : questions) {
            sb.append(heading(q, keys)).append(q.getQuestion()).append('\n');
            appendOptions(sb, q);
            sb.append('\n');
        }
        return sb.toString();
    }

    /** One question without a key — for a re-check of a single question, where nothing is matched back. */
    static String formatOneWithOptions(ExtractedQuestion q) {
        StringBuilder sb = new StringBuilder();
        sb.append('Q').append(q.getQuestionNumber()).append(": ").append(q.getQuestion()).append('\n');
        appendOptions(sb, q);
        return sb.toString();
    }

    private static void appendOptions(StringBuilder sb, ExtractedQuestion q) {
        List<String> options = q.getOptions();
        for (int i = 0; i < options.size(); i++) {
            sb.append("  ").append(optionLabel(i)).append(") ").append(options.get(i)).append('\n');
        }
        if (q.getCorrectAnswer() != null && !q.getCorrectAnswer().isBlank()) {
            sb.append("  Recorded correct answer: ").append(q.getCorrectAnswer()).append('\n');
        }
    }

    /** Question text only, no options — for checks that only care about the question itself. */
    static String formatQuestionsOnly(List<ExtractedQuestion> questions, QcQuestionKeys keys) {
        StringBuilder sb = new StringBuilder();
        for (ExtractedQuestion q : questions) {
            sb.append(heading(q, keys)).append(q.getQuestion()).append('\n');
        }
        return sb.toString();
    }

    private static String heading(ExtractedQuestion q, QcQuestionKeys keys) {
        return "[" + keys.keyOf(q) + "] Q" + q.getQuestionNumber() + ": ";
    }

    static String optionLabel(int index) {
        return String.valueOf((char) ('A' + index));
    }
}
