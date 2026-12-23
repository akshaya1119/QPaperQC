package com.qpaperqc.backend.application.idml;

import java.util.Map;

/**
 * How the questions are set in the exported IDML: the paper's font size and spacing, and — for any
 * question that needs it — its own font size and spacing (Export to IDML screen). A spacing left null
 * is "standard": exactly what the export writes without settings. All values in points.
 *
 * <ul>
 *   <li>{@code spaceAfterQuestion}: between the question text and its first option.</li>
 *   <li>{@code spaceAfterOptions}: below the last option — the bottom padding of its table cell, or the
 *       room below its box (one-column papers keep at least {@link IdmlTemplateGenerator#SINGLE_BOX_GAP}
 *       between boxes).</li>
 *   <li>{@code spaceBetweenOptions}: between one option and the next — the whole paper only.</li>
 * </ul>
 * Bilingual papers: spacing applies to both languages, so a question's two columns stay aligned; the Hindi
 * column may have its own font size ({@code otherFontSize}, paper-wide and per question — null = as English).
 */
public record IdmlFormat(double fontSize, Double spaceAfterQuestion, Double spaceAfterOptions, Double spaceBetweenOptions,
                         Map<String, QuestionFormat> questions, Double otherFontSize) {

    /** One question's own settings; a null value means "as the paper". {@code otherFontSize}: its Hindi
     * column's size (bilingual papers). {@code spaceBetweenOptions}: extra space between each option. */
    public record QuestionFormat(Double fontSize, Double spaceAfterQuestion, Double spaceAfterOptions,
                                 Double otherFontSize, Double spaceBetweenOptions) {
        public QuestionFormat(Double fontSize, Double spaceAfterQuestion, Double spaceAfterOptions) {
            this(fontSize, spaceAfterQuestion, spaceAfterOptions, null, null);
        }

        public QuestionFormat(Double fontSize, Double spaceAfterQuestion, Double spaceAfterOptions, Double otherFontSize) {
            this(fontSize, spaceAfterQuestion, spaceAfterOptions, otherFontSize, null);
        }
    }

    public IdmlFormat {
        questions = questions == null ? Map.of() : Map.copyOf(questions);
    }

    /** {@code otherFontSize} (the Hindi column of a bilingual paper) null = the same as {@code fontSize}. */
    public IdmlFormat(double fontSize, Double spaceAfterQuestion, Double spaceAfterOptions, Double spaceBetweenOptions,
                      Map<String, QuestionFormat> questions) {
        this(fontSize, spaceAfterQuestion, spaceAfterOptions, spaceBetweenOptions, questions, null);
    }

    /** No settings: the export as it always was, at {@code fontSize}. */
    public static IdmlFormat standard(double fontSize) {
        return new IdmlFormat(fontSize, null, null, null, Map.of(), null);
    }

    /** The question's size — in a bilingual paper, its English column's. */
    public double fontSize(String question) {
        QuestionFormat own = questions.get(question);
        return own != null && own.fontSize() != null ? own.fontSize() : fontSize;
    }

    /** A bilingual question's Hindi column size: its own, else the paper's Hindi size, else as its English. */
    public double otherFontSize(String question) {
        QuestionFormat own = questions.get(question);
        if (own != null && own.otherFontSize() != null) {
            return own.otherFontSize();
        }
        return otherFontSize != null ? otherFontSize : fontSize(question);
    }

    public Double spaceAfterQuestion(String question) {
        QuestionFormat own = questions.get(question);
        return own != null && own.spaceAfterQuestion() != null ? own.spaceAfterQuestion() : spaceAfterQuestion;
    }

    public Double spaceAfterOptions(String question) {
        QuestionFormat own = questions.get(question);
        return own != null && own.spaceAfterOptions() != null ? own.spaceAfterOptions() : spaceAfterOptions;
    }

    /** Between options, in points (standard: 0). */
    public double between() {
        return spaceBetweenOptions == null ? 0 : spaceBetweenOptions;
    }

    /** Between options for one question, in points (its own if set, else the paper's). */
    public double between(String question) {
        QuestionFormat own = questions.get(question);
        return own != null && own.spaceBetweenOptions() != null ? own.spaceBetweenOptions() : between();
    }
}
