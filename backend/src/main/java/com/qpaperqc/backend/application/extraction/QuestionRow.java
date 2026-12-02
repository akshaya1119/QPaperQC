package com.qpaperqc.backend.application.extraction;

import java.util.List;

/**
 * The only shape the next stage (persistence, or a future Excel export) needs to know about —
 * deliberately decoupled from both the Gemini response shape and the persistence entities.
 * See question-extractor.md §9.
 *
 * <p>{@code pageNumber} is relative to whatever PDF bytes were actually sent to Gemini for this
 * row (a chunk, or a sub-chunk after truncation-resplitting) — {@code null} if Gemini couldn't
 * determine it. {@link com.qpaperqc.backend.application.extraction.QuestionExtractionService}
 * converts it to the manuscript's absolute page number before persisting, since only it knows
 * which absolute page each chunk started on.
 *
 * <p>{@code hasImage}/{@code imageBox} are only ever populated when the manuscript opted into
 * image capture at Receiving Manuscript time (see {@code imageCaptureEnabled} threaded through
 * this whole pipeline) — otherwise both stay null, matching the unchanged extraction schema used
 * for every other manuscript. {@code imageBox} is normalized (0–1) relative to the single page
 * {@code pageNumber} refers to, not the whole chunk — so, unlike {@code pageNumber}, it needs no
 * chunk-relative-to-absolute conversion; the same normalized box is valid however that page is
 * numbered.
 *
 * <p>{@code optionLabels} is parallel to {@code options} by index — the label/marker printed
 * immediately before each option in the source (e.g. "1", "A"), or a shorter list (possibly
 * empty) than {@code options} if Gemini didn't report one for every option.
 *
 * <p>{@code groupRef} links the question to the passage / shared-figure group it is based on
 * ({@link QuestionGroupRow}), or is null for a standalone question. Straight from Gemini it is
 * local to one extraction call; when built from stored data it is "G" + the group number.
 *
 * <p>{@code layout} is {@link #PAIRED} or {@link #SINGLE} on a bilingual paper (which may mix both
 * section by section), else null. {@code column} is {@link #LEFT} or {@link #RIGHT} — the printed
 * column the question starts in — or null if unknown.
 */
public record QuestionRow(
        String questionNumber,
        String language,
        String question,
        List<String> options,
        List<String> optionLabels,
        String correctAnswer,
        Integer pageNumber,
        Boolean hasImage,
        ImageBox imageBox,
        String groupRef,
        String layout,
        String column
) {

    /** Printed twice, side by side, as a translation pair sharing one question number. */
    public static final String PAIRED = "PAIRED";
    /** Printed once, in one language — e.g. a Hindi-only section of a bilingual paper. */
    public static final String SINGLE = "SINGLE";
    /** The printed column a question starts in on its page. */
    public static final String LEFT = "LEFT";
    public static final String RIGHT = "RIGHT";

    QuestionRow withGroupRef(String newRef) {
        return new QuestionRow(questionNumber, language, question, options, optionLabels, correctAnswer,
                pageNumber, hasImage, imageBox, newRef, layout, column);
    }

    /** Normalized (0–1) bounding box of a detected diagram/image, relative to the page it's on. */
    public record ImageBox(double x, double y, double width, double height) {
    }
}
