package com.qpaperqc.backend.web.dto;

import java.util.List;

/** rowFormat is required only when the resolved paper type is Bilingual — "ONE_ROW" or "TWO_ROW".
 * fontSize (points, 8–18 in steps of 0.5) is optional: null means the size the manuscript was last
 * exported with, or the template's 12. columns (single-language papers only) is "ONE_COLUMN" or
 * "TWO_COLUMN"; null means as last exported, or one column. format: the spacing and any question's own
 * settings — null means as last exported (or standard). targetPages: optional user target content page
 * count to fit the paper into (null uses Page Count Master's Expected Pages / auto balance). */
public record IdmlExportRequest(String rowFormat, Double fontSize, String columns, Format format,
                                Integer targetPages, ResolvedLayout resolvedLayout) {

    public IdmlExportRequest(String rowFormat, Double fontSize, String columns) {
        this(rowFormat, fontSize, columns, null, null, null);
    }

    public IdmlExportRequest(String rowFormat, Double fontSize, String columns, Format format) {
        this(rowFormat, fontSize, columns, format, null, null);
    }

    public IdmlExportRequest(String rowFormat, Double fontSize, String columns, Format format, Integer targetPages) {
        this(rowFormat, fontSize, columns, format, targetPages, null);
    }

    /** Exact UI-rendered layout from Export to IDML preview so exported IDML matches the UI 1:1. */
    public record ResolvedLayout(
            List<Integer> questionsPerPage,
            List<Integer> leftCounts,
            List<Boolean> pairedPages,
            List<ResolvedQuestion> questions
    ) {
    }

    public record ResolvedQuestion(
            String questionNumber,
            Double spaceAfterQuestion,
            Double spaceAfterOptions,
            Double spaceBetweenOptions,
            Double height,
            Double pairedRowHeight,
            Double bilingualEnHeight,
            Double bilingualHiHeight
    ) {
    }

    /** Points; a null spacing is "standard". {@code questions}: only the questions with their own settings.
     * {@code pagePattern}: "Questions on each page" for this manuscript — null follows Page Count Master,
     * blank means none (pages filled by height), else e.g. "4,4,3" or "15x4, 5x3". */
    public record Format(Double spaceAfterQuestion, Double spaceAfterOptions, Double spaceBetweenOptions,
                         List<QuestionFormat> questions, String pagePattern, Double otherFontSize) {
        public Format(Double spaceAfterQuestion, Double spaceAfterOptions, Double spaceBetweenOptions,
                      List<QuestionFormat> questions) {
            this(spaceAfterQuestion, spaceAfterOptions, spaceBetweenOptions, questions, null, null);
        }
    }

    /** A question's own settings; a null value means "as the paper". {@code otherFontSize}: bilingual Hindi column. */
    public record QuestionFormat(String questionNumber, Double fontSize, Double spaceAfterQuestion, Double spaceAfterOptions,
                                 Double otherFontSize) {
        public QuestionFormat(String questionNumber, Double fontSize, Double spaceAfterQuestion, Double spaceAfterOptions) {
            this(questionNumber, fontSize, spaceAfterQuestion, spaceAfterOptions, null);
        }
    }
}
