package com.qpaperqc.backend.application.jumbling;

import com.qpaperqc.backend.web.dto.QuestionMapping;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Builds the per-copy {@link QuestionMapping} list — new sequential number, option slots, and page
 * numbers — from a copy's flattened question order and page order. Shared by every jumbling logic's
 * {@code generate()} and by {@link JumblingQueryService#getLatest}, since this shape doesn't depend
 * on which logic produced {@code questionOrder}/{@code pageOrder}, only on what's already there.
 */
final class JumblingMappingBuilder {

    private JumblingMappingBuilder() {
    }

    /** {@code optionOrderByQuestionNumber} — Logic 3 only: each question's own new-order option
     * letters (already filtered down to that question's real options). Pass {@code null} for logics
     * that don't reorder options (Logic 1/2) — options then keep their master order, identity-mapped
     * (Option Number in Copy == Option In Master), same behavior as before Logic 3 existed. */
    static List<QuestionMapping> build(List<String> questionOrder, List<Integer> pageOrder,
                                        JumblingContextResolver.Context ctx,
                                        Map<String, List<String>> optionOrderByQuestionNumber) {
        return build(questionOrder, pageOrder, null, ctx, optionOrderByQuestionNumber);
    }

    /** {@code pageSizes}: questions per content page of the copy — only for "As Per Excel" copies,
     * whose pages are re-filled by height ({@code null}/empty for every other logic). */
    static List<QuestionMapping> build(List<String> questionOrder, List<Integer> pageOrder, List<Integer> pageSizes,
                                        JumblingContextResolver.Context ctx,
                                        Map<String, List<String>> optionOrderByQuestionNumber) {
        List<JumblingPageNumbers.PageNumbers> pageNumbers = pageSizes == null || pageSizes.isEmpty()
                ? JumblingPageNumbers.derive(pageOrder, ctx.questionSlices(), questionOrder)
                : JumblingPageNumbers.deriveFromPageSizes(ctx.questionSlices(), questionOrder, pageSizes);
        List<QuestionMapping> mapping = new ArrayList<>(questionOrder.size());
        for (int i = 0; i < questionOrder.size(); i++) {
            String originalNumber = questionOrder.get(i);
            JumblingPageNumbers.PageNumbers pages = pageNumbers.get(i);

            List<String> masterLabels = ctx.optionLabelsByQuestionNumber().getOrDefault(originalNumber, List.of());
            List<String> newOrderLabels = optionOrderByQuestionNumber != null
                    ? optionOrderByQuestionNumber.getOrDefault(originalNumber, masterLabels)
                    : masterLabels;

            List<QuestionMapping.OptionMapping> options = new ArrayList<>(masterLabels.size());
            for (int o = 0; o < masterLabels.size(); o++) {
                // Slot o's standard name (masterLabels' own o-th label — options keep their fixed
                // A/B/C/D slot names) vs. the original letter now sitting in that slot.
                options.add(new QuestionMapping.OptionMapping(masterLabels.get(o), newOrderLabels.get(o)));
            }

            mapping.add(new QuestionMapping(originalNumber, zeroPad(i + 1, ctx.numberWidth()), options,
                    pages.master(), pages.copy()));
        }
        return mapping;
    }

    private static String zeroPad(int value, int width) {
        return String.format("%0" + width + "d", value);
    }
}
