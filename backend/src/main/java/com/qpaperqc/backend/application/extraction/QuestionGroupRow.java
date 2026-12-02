package com.qpaperqc.backend.application.extraction;

/**
 * One language's copy of a question group as Gemini reported it — a PASSAGE printed before the
 * questions based on it, or a FIGURE shared by several questions (printed after the first of them).
 * Questions point at it through {@link QuestionRow#groupRef()}.
 *
 * <p>{@code groupRef} is only meaningful within one extraction pass: Gemini assigns it per call, so
 * {@link QuestionExtractionService} namespaces it per call and stitches groups split across chunk
 * boundaries before persisting, where it becomes a stable group number (G1, G2, …).
 * {@code pageNumber} follows the same chunk-relative-then-absolute convention as
 * {@link QuestionRow#pageNumber()}; {@code imageBox} is only set for a FIGURE when image capture is
 * enabled.
 */
public record QuestionGroupRow(
        String groupRef,
        String kind,
        String language,
        String heading,
        String text,
        Integer pageNumber,
        QuestionRow.ImageBox imageBox
) {

    QuestionGroupRow withRef(String newRef) {
        return new QuestionGroupRow(newRef, kind, language, heading, text, pageNumber, imageBox);
    }

    QuestionGroupRow withAbsolutePage(int startPage) {
        return pageNumber == null ? this
                : new QuestionGroupRow(groupRef, kind, language, heading, text, startPage + pageNumber - 1, imageBox);
    }
}
