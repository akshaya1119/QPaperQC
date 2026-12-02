package com.qpaperqc.backend.application.idml;

import java.util.List;

/**
 * Predicts how tall a question will be once InDesign sets it, so the export can fill each page by
 * height instead of a fixed number of questions per page.
 *
 * <p>Measured, not guessed: on 3126 (newfile.idml, re-exported from InDesign; 260 bilingual rows,
 * 12 pt, 243 pt columns) row height was a straight line in the number of text lines — options
 * {@code 20.6 + 16 × lines} (exact), question text {@code 20.2 + 17.3 × lines} (within 2.4 pt for
 * 9 in 10 questions), with about 50 English / 61 Hindi characters to a line. Counting lines, not
 * characters, is what matters: every option starts its own line. Other widths and font sizes scale
 * from those figures (characters per line with the width and inversely with the size, line height
 * with the size); single-language papers and the one-row layout are derived the same way and are
 * less certain, which the page-filling safety margin absorbs.
 */
final class IdmlLayoutEstimator {

    static final double DEFAULT_FONT_SIZE = 12;

    // Bilingual, 12 pt, 243 pt column — measured. English: measured when English was set in Adobe
    // Devanagari's Latin; English is now Minion Pro, which is wider — re-measured 2026-11-22 against the
    // rows InDesign laid out for A090101T (100 bilingual questions, 14.5 pt): with 52/50 characters a line
    // 29 rows came out taller than estimated (up to 32 pt — overflowing pages, overlapping single-language
    // boxes); with 80% of that, none did. Hindi unchanged.
    private static final double MINION_PRO_WIDTH = 0.8;
    private static final double STEM_CHARS_EN = 52 * MINION_PRO_WIDTH;
    private static final double STEM_CHARS_OTHER = 61;
    private static final double OPTION_CHARS_EN = 50 * MINION_PRO_WIDTH;
    private static final double OPTION_CHARS_OTHER = 61;
    private static final double STEM_LINE = 17.27;
    private static final double OPTION_LINE = 16;
    private static final double STEM_ROW_OVERHEAD = 20.2;
    private static final double OPTION_ROW_OVERHEAD = 20.6;
    private static final double HEADING_LINE = 15;
    private static final double HEADING_ROW_OVERHEAD = 11;
    private static final double EMPTY_HEADING_ROW = 1;
    private static final double IMAGE_ROW = 44;

    /** A single-language question box (504 pt, no insets) against a bilingual column's text (243 pt less
     * 6 pt insets each side = 231 pt). */
    private static final double SINGLE_WIDTH_FACTOR = 504.0 / 231.0;
    /** A two-column single-language box is as wide as a bilingual column, without its cell insets. */
    private static final double TWO_COLUMN_WIDTH_FACTOR = 1.05;
    /** A single-language box has no cell insets — only the two small paragraph-end lines. */
    private static final double SINGLE_BOX_OVERHEAD = 8;
    /** Spare room in every single-language box, in lines: InDesign shrinks a box that is too tall, but a
     * box that is too short grows into the one below it — so err on the tall side. */
    private static final double SINGLE_BOX_SPARE_LINES = 0.5;

    private final double fontSize;

    IdmlLayoutEstimator(double fontSize) {
        this.fontSize = fontSize;
    }

    private double scale() {
        return fontSize / DEFAULT_FONT_SIZE;
    }

    /** Height of one question as laid out: its heading (if the paper has the heading layout), text, image and options. */
    double height(IdmlTemplateGenerator.Question q, IdmlTemplateGenerator.Language language,
                  IdmlTemplateGenerator.RowFormat rowFormat, boolean headingLayout,
                  IdmlTemplateGenerator.GroupHeading heading) {
        return height(q, language, rowFormat, IdmlTemplateGenerator.Columns.ONE_COLUMN, headingLayout, heading);
    }

    /** As above; {@code columns} is the single-language layout (a two-column box is narrower, so taller). */
    double height(IdmlTemplateGenerator.Question q, IdmlTemplateGenerator.Language language,
                  IdmlTemplateGenerator.RowFormat rowFormat, IdmlTemplateGenerator.Columns columns,
                  boolean headingLayout, IdmlTemplateGenerator.GroupHeading heading) {
        if (language == IdmlTemplateGenerator.Language.SINGLE && columns == IdmlTemplateGenerator.Columns.TWO_COLUMN) {
            // Two columns are one-column tables as wide as a bilingual column: a question's row is a
            // bilingual row with one language (measured).
            boolean devanagari = IdmlTemplateGenerator.hasDevanagari(q.stemEn(), q.optionsEn());
            IdmlTemplateGenerator.Question asRow = devanagari
                    ? new IdmlTemplateGenerator.Question(q.questionNumber(), null, null, q.stemEn(), q.optionsEn(), q.hasImage())
                    : new IdmlTemplateGenerator.Question(q.questionNumber(), q.stemEn(), q.optionsEn(), null, null, q.hasImage());
            IdmlTemplateGenerator.GroupHeading rowHeading = heading == null ? null
                    : new IdmlTemplateGenerator.GroupHeading(heading.english(), null);
            return height(asRow, IdmlTemplateGenerator.Language.BILINGUAL, IdmlTemplateGenerator.RowFormat.ONE_ROW,
                    IdmlTemplateGenerator.Columns.ONE_COLUMN, headingLayout, rowHeading);
        }
        if (language == IdmlTemplateGenerator.Language.SINGLE) {
            double width = columns == IdmlTemplateGenerator.Columns.TWO_COLUMN ? TWO_COLUMN_WIDTH_FACTOR : SINGLE_WIDTH_FACTOR;
            // A single-language paper may be in Hindi/Marathi: Devanagari text is set (and wraps) like the
            // Hindi column of a bilingual paper.
            boolean devanagari = IdmlTemplateGenerator.hasDevanagari(q.stemEn(), q.optionsEn());
            double stemChars = devanagari ? STEM_CHARS_OTHER : STEM_CHARS_EN;
            double optionChars = devanagari ? OPTION_CHARS_OTHER : OPTION_CHARS_EN;
            double h = SINGLE_BOX_OVERHEAD + SINGLE_BOX_SPARE_LINES * STEM_LINE * scale()
                    + STEM_LINE * scale() * lines(stem(q.questionNumber(), q.stemEn()), stemChars * width)
                    + OPTION_LINE * scale() * optionLines(q.optionsEn(), optionChars * width);
            if (q.hasImage()) {
                h += IMAGE_ROW;
            }
            if (heading != null && heading.english() != null && !heading.english().isBlank()) {
                h += 4 + HEADING_LINE * scale() * lines(heading.english(), STEM_CHARS_EN * width);
            }
            return h;
        }

        double stemLines = Math.max(lines(stem(q.questionNumber(), q.stemEn()), STEM_CHARS_EN),
                lines(stem(q.questionNumber(), q.stemHi()), STEM_CHARS_OTHER));
        double optionLines = Math.max(optionLines(q.optionsEn(), OPTION_CHARS_EN),
                optionLines(q.optionsHi(), OPTION_CHARS_OTHER));
        double h;
        if (rowFormat == IdmlTemplateGenerator.RowFormat.ONE_ROW && !q.hasImage()) {
            h = OPTION_ROW_OVERHEAD + 3 + STEM_LINE * scale() * stemLines + OPTION_LINE * scale() * optionLines;
        } else {
            h = STEM_ROW_OVERHEAD + STEM_LINE * scale() * stemLines
                    + OPTION_ROW_OVERHEAD + OPTION_LINE * scale() * optionLines
                    + (q.hasImage() ? IMAGE_ROW : 0);
        }
        if (headingLayout) {
            boolean filled = heading != null && ((heading.english() != null && !heading.english().isBlank())
                    || (heading.other() != null && !heading.other().isBlank()));
            h += filled
                    ? HEADING_ROW_OVERHEAD + HEADING_LINE * scale() * Math.max(
                            lines(heading.english(), STEM_CHARS_EN), lines(heading.other(), STEM_CHARS_OTHER))
                    : EMPTY_HEADING_ROW;
        }
        return h;
    }

    /**
     * A question's height with its own settings ({@link IdmlFormat}): measured at its own font size, plus
     * the difference its spacing makes against the standard spacing the measurements were taken with.
     */
    static double height(IdmlTemplateGenerator.Question q, IdmlTemplateGenerator.Language language,
                         IdmlTemplateGenerator.RowFormat rowFormat, IdmlTemplateGenerator.Columns columns,
                         boolean headingLayout, IdmlTemplateGenerator.GroupHeading heading, IdmlFormat format) {
        String number = q.questionNumber();
        double base = language == IdmlTemplateGenerator.Language.BILINGUAL && format.otherFontSize(number) != format.fontSize(number)
                ? bilingualHeight(q, rowFormat, headingLayout, heading, format.fontSize(number), format.otherFontSize(number))
                : new IdmlLayoutEstimator(format.fontSize(number)).height(q, language, rowFormat, columns, headingLayout, heading);
        boolean table = language == IdmlTemplateGenerator.Language.BILINGUAL || columns == IdmlTemplateGenerator.Columns.TWO_COLUMN;
        // Bilingual Two Row (no image): text and options in separate rows — standard gap 1 + 6 + 6.
        boolean separateRows = language == IdmlTemplateGenerator.Language.BILINGUAL
                && rowFormat == IdmlTemplateGenerator.RowFormat.TWO_ROW && !q.hasImage();
        double delta = 0;
        Double afterQuestion = format.spaceAfterQuestion(number);
        if (afterQuestion != null) {
            delta += afterQuestion - (separateRows ? 13 : 1);
        }
        int options = Math.max(q.optionsEn() == null ? 0 : q.optionsEn().size(), q.optionsHi() == null ? 0 : q.optionsHi().size());
        delta += format.between() * Math.max(0, options - 1);
        Double afterOptions = format.spaceAfterOptions(number);
        if (afterOptions != null) {
            delta += table ? afterOptions - 6 : Math.max(0, afterOptions - IdmlTemplateGenerator.SINGLE_BOX_GAP);
        }
        return Math.max(1, base + delta);
    }

    /**
     * A bilingual question whose English and Hindi columns have different font sizes: each language's text
     * and options measured at its own size; a row is as tall as its taller column (the same rows and
     * padding as {@link #height} — with equal sizes the two give the same result).
     */
    static double bilingualHeight(IdmlTemplateGenerator.Question q, IdmlTemplateGenerator.RowFormat rowFormat,
                                  boolean headingLayout, IdmlTemplateGenerator.GroupHeading heading,
                                  double englishSize, double otherSize) {
        IdmlLayoutEstimator en = new IdmlLayoutEstimator(englishSize);
        IdmlLayoutEstimator hi = new IdmlLayoutEstimator(otherSize);
        double stem = Math.max(STEM_LINE * en.scale() * en.lines(stem(q.questionNumber(), q.stemEn()), STEM_CHARS_EN),
                STEM_LINE * hi.scale() * hi.lines(stem(q.questionNumber(), q.stemHi()), STEM_CHARS_OTHER));
        double options = Math.max(OPTION_LINE * en.scale() * en.optionLines(q.optionsEn(), OPTION_CHARS_EN),
                OPTION_LINE * hi.scale() * hi.optionLines(q.optionsHi(), OPTION_CHARS_OTHER));
        double h = rowFormat == IdmlTemplateGenerator.RowFormat.ONE_ROW && !q.hasImage()
                ? OPTION_ROW_OVERHEAD + 3 + stem + options
                : STEM_ROW_OVERHEAD + stem + OPTION_ROW_OVERHEAD + options + (q.hasImage() ? IMAGE_ROW : 0);
        // The heading row (paper size) as height() counts it.
        double withHeading = en.height(q, IdmlTemplateGenerator.Language.BILINGUAL, rowFormat, headingLayout, heading);
        double without = en.height(q, IdmlTemplateGenerator.Language.BILINGUAL, rowFormat, false, null);
        return h + (withHeading - without);
    }

    private static String stem(String number, String text) {
        return number + ".\t" + (text == null ? "" : text);
    }

    private double optionLines(List<String> options, double charsPerLineAt12) {
        if (options == null) {
            return 0;
        }
        double total = 0;
        for (int i = 0; i < options.size(); i++) {
            total += lines("(" + (char) ('A' + i) + ")\t" + options.get(i), charsPerLineAt12);
        }
        return total;
    }

    /** Lines the text wraps into: each line break starts a new line, each line at least one. */
    double lines(String text, double charsPerLineAt12) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        double charsPerLine = charsPerLineAt12 / scale();
        double total = 0;
        for (String line : text.split("\n", -1)) {
            total += Math.max(1, Math.ceil(visibleLength(line) / charsPerLine));
        }
        return total;
    }

    /** Characters as they will print — math delimiters and the like don't take space. */
    private static int visibleLength(String line) {
        int length = 0;
        for (IdmlRichText.Piece piece : IdmlRichText.pieces(line)) {
            if (!piece.isBreak()) {
                length += piece.text().length();
            }
        }
        return length;
    }
}
