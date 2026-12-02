package com.qpaperqc.backend.application.jumbling;

import java.util.ArrayList;
import java.util.List;

/**
 * The page-reorder + within-page-question-reorder computation shared by every jumbling logic that
 * includes it (Logic 2 alone, and Logic 3 which adds an option reorder on top) — extracted once a
 * second real consumer needed it, so the two don't compute this differently by accident. Pages
 * reorder via {@link PageReorderAlgorithm#generatePageOrders}; within each (already-reordered) page,
 * questions reorder via a second, independently-chained permutation
 * ({@link PageReorderAlgorithm#generatePositionOrders}) applied to every page's own question slice,
 * short pages handled by {@link PageReorderAlgorithm#applyPermutationToSlice}.
 */
final class PageAndQuestionOrdering {

    private PageAndQuestionOrdering() {
    }

    record Result(List<List<Integer>> pageOrders, List<List<String>> questionOrders) {
    }

    static Result compute(List<Integer> pagePositions, List<Integer> questionPositions, int copyCount,
                           JumblingContextResolver.Context ctx) {
        List<List<Integer>> pageOrders = PageReorderAlgorithm.generatePageOrders(pagePositions, ctx.contentPages(), copyCount, ctx.lastPageMovable());
        List<List<Integer>> withinPageOrders = PageReorderAlgorithm.generatePositionOrders(
                questionPositions, ctx.questionsPerPage(), copyCount, "question position", "question(s) on this page");

        List<List<String>> questionOrders = new ArrayList<>();
        for (int m = 0; m < copyCount; m++) {
            List<Integer> pageOrder = pageOrders.get(m);
            List<Integer> withinPageOrder = withinPageOrders.get(m);
            List<String> questionOrder = new ArrayList<>();
            for (int masterPageNumber : pageOrder) {
                List<String> pageSlice = ctx.questionSlices().get(masterPageNumber - 1);
                questionOrder.addAll(PageReorderAlgorithm.applyPermutationToSlice(pageSlice, withinPageOrder));
            }
            questionOrders.add(questionOrder);
        }
        return new Result(pageOrders, questionOrders);
    }
}
