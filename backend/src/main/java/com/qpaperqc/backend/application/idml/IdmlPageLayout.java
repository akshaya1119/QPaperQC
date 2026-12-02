package com.qpaperqc.backend.application.idml;

/**
 * The content-page / rough-work-page split for a given question count and {@code PageCountMaster}
 * budget — the same arithmetic {@link IdmlTemplateGenerator} itself lays pages out with (one
 * content page per {@code questionsPerPage} questions, rough work filling the rest of {@code
 * expectedPages}). Shared so {@link IdmlExportService}, {@link IdmlImportService}'s cover-page
 * arithmetic check, and the jumbling engine can't drift apart on this formula.
 */
public final class IdmlPageLayout {

    private IdmlPageLayout() {
    }

    public record Layout(int contentPages, int roughWorkPages) {
    }

    public static Layout compute(int questionCount, int questionsPerPage, int expectedPages) {
        int contentPages = (int) Math.ceil(questionCount / (double) questionsPerPage);
        return new Layout(contentPages, Math.max(0, expectedPages - contentPages));
    }

    /** A human can only add pages InDesign doesn't already account for — cover pages, at the start
     * and/or end. So the file's real total must equal covers + this computed content/rough-work
     * split exactly, or the human-entered cover counts (or the file itself) are wrong. */
    public static boolean coverCountsAccountForTotal(Layout layout, int frontCoverPageCount,
                                                       int backCoverPageCount, int actualPageCount) {
        return frontCoverPageCount + layout.contentPages() + layout.roughWorkPages() + backCoverPageCount == actualPageCount;
    }
}
