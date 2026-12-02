package com.qpaperqc.backend.web.dto;

import java.util.List;

/** {@code tightSpacing}: "As Per Excel" only — the spacing (pt) this set was tightened to so it keeps the
 * original number of pages; null when it fitted as it was. */
public record JumblingCopyResponse(
        int copyIndex,
        List<Integer> pageOrder,
        List<QuestionMapping> questionMapping,
        Double tightSpacing
) {
    public JumblingCopyResponse(int copyIndex, List<Integer> pageOrder, List<QuestionMapping> questionMapping) {
        this(copyIndex, pageOrder, questionMapping, null);
    }
}
