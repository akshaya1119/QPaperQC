package com.qpaperqc.backend.application.idml;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Decides how many questions go on each content page: as many as fit by height, in order — more
 * than the Page Count Master's "questions per page" when they are short, fewer when they are long —
 * so pages are neither half empty nor overflowing. A passage/figure group is kept on one page: if
 * it doesn't fit in what is left of a page but would fit on a fresh one, it starts the next page.
 */
final class IdmlPagePlanner {

    /** Usable height of a content page (720 pt page less 36 pt margins top and bottom). */
    static final double PAGE_CONTENT_HEIGHT = IdmlTemplateGenerator.PAGE_HEIGHT - 2 * IdmlTemplateGenerator.MARGIN;
    /** Kept free on every page for estimate error — about one line of text. */
    static final double SAFETY_MARGIN = 20;
    static final double CAPACITY = PAGE_CONTENT_HEIGHT - SAFETY_MARGIN;

    private IdmlPagePlanner() {
    }

    /**
     * @param heights   each question's estimated height, in paper order
     * @param groupKeys each question's group (passage/figure), null when it has none
     * @param gap       space added between two questions on a page (single-language boxes), else 0
     * @return the number of questions on each content page, in order
     */
    static List<Integer> plan(List<Double> heights, List<Integer> groupKeys, double gap) {
        List<Integer> pages = new ArrayList<>();
        int onPage = 0;
        double used = 0;
        int i = 0;
        Integer splitGroup = null; // a group too tall for one page — its questions then just fill pages in order
        while (i < heights.size()) {
            Integer key = groupKeys == null ? null : groupKeys.get(i);
            int end = key != null && key.equals(splitGroup) ? i + 1 : groupEnd(groupKeys, i);
            double groupHeight = 0;
            for (int j = i; j < end; j++) {
                groupHeight += heights.get(j) + (j > i ? gap : 0);
            }
            double needed = groupHeight + (onPage > 0 ? gap : 0);
            boolean wholeGroup = end - i > 1;
            if (onPage > 0 && used + needed > CAPACITY && (groupHeight <= CAPACITY || !wholeGroup)) {
                pages.add(onPage); // doesn't fit here — start a new page
                onPage = 0;
                used = 0;
                continue;
            }
            if (wholeGroup && groupHeight > CAPACITY) {
                // A group taller than a page can't be kept together: place its questions one by one.
                splitGroup = key;
                end = i + 1;
                needed = heights.get(i) + (onPage > 0 ? gap : 0);
                if (onPage > 0 && used + needed > CAPACITY) {
                    pages.add(onPage);
                    onPage = 0;
                    used = 0;
                    continue;
                }
            }
            used += needed;
            onPage += end - i;
            i = end;
        }
        if (onPage > 0) {
            pages.add(onPage);
        }
        return pages;
    }

    /**
     * The two-column layout (single-language papers): a page's questions go down the left column as far
     * as they fit, then down the right — exactly as the export lays them out — and the page takes
     * questions while they still fit that way, so no column space is held back. A passage/figure group
     * is kept on one page (it may continue into the right column), as above; a group taller than a
     * whole page is placed question by question.
     */
    static List<Integer> planTwoColumns(List<Double> heights, List<Integer> groupKeys, double gap) {
        List<Integer> pages = new ArrayList<>();
        List<Double> page = new ArrayList<>();
        int i = 0;
        Integer splitGroup = null;
        while (i < heights.size()) {
            Integer key = groupKeys == null ? null : groupKeys.get(i);
            int end = key != null && key.equals(splitGroup) ? i + 1 : groupEnd(groupKeys, i);
            List<Double> group = heights.subList(i, end);
            boolean wholeGroup = end - i > 1;
            List<Double> with = new ArrayList<>(page);
            with.addAll(group);
            if (!page.isEmpty() && !fitsTwoColumns(with, gap)) {
                if (fitsTwoColumns(group, gap) || !wholeGroup) {
                    pages.add(page.size()); // doesn't fit here — start a new page
                    page = new ArrayList<>();
                    continue;
                }
            }
            if (wholeGroup && !fitsTwoColumns(group, gap)) {
                splitGroup = key; // too tall for one page even alone: its questions just fill pages in order
                continue;
            }
            page.addAll(group);
            i = end;
        }
        if (!page.isEmpty()) {
            pages.add(page.size());
        }
        return pages;
    }

    /** Whether these questions fit on one two-column page: down the left column until the next one would
     * pass the bottom, then down the right (a question alone in a column always counts as placed). */
    static boolean fitsTwoColumns(List<Double> heights, double gap) {
        double used = 0;
        int inColumn = 0;
        boolean right = false;
        for (double h : heights) {
            double needed = used + (inColumn > 0 ? gap : 0) + h;
            if (inColumn > 0 && needed > CAPACITY) {
                if (right) {
                    return false;
                }
                right = true;
                used = 0;
                inColumn = 0;
                needed = h;
            }
            used = needed;
            inColumn++;
        }
        return true;
    }

    /** One past the last consecutive question sharing question {@code i}'s group (just {@code i + 1} for none). */
    private static int groupEnd(List<Integer> groupKeys, int i) {
        Integer key = groupKeys == null ? null : groupKeys.get(i);
        int end = i + 1;
        if (key == null) {
            return end;
        }
        while (end < groupKeys.size() && Objects.equals(groupKeys.get(end), key)) {
            end++;
        }
        return end;
    }

    /** The old fixed split — {@code questionsPerPage} on every page, the remainder on the last. */
    static List<Integer> fixed(int questionCount, int questionsPerPage) {
        List<Integer> pages = new ArrayList<>();
        for (int start = 0; start < questionCount; start += questionsPerPage) {
            pages.add(Math.min(questionsPerPage, questionCount - start));
        }
        return pages;
    }
}
