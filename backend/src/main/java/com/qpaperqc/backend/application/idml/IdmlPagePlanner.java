package com.qpaperqc.backend.application.idml;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Decides how many questions go on each content page and distributes remaining vertical space
 * evenly across inter-option, question-to-option, and inter-question gaps across the booklet.
 *
 * <p>For automatic pagination, a greedy pass determines the minimum feasible page count (respecting
 * {@link #CAPACITY} and passage/figure group cohesion), and a dynamic-programming pass balances
 * occupied height and question counts across those pages. Unused vertical space on each page or
 * column is then distributed proportionally across space between options, space after question stem,
 * and space between questions while keeping intra-question line spacing at or above
 * {@link IdmlTemplateGenerator#MIN_LINE_SPACING}.
 */
public final class IdmlPagePlanner {

    /** Usable height of an A4 content page (841.89 pt page less 85.04 pt top and bottom margins = 671.81 pt). */
    static final double PAGE_CONTENT_HEIGHT = IdmlTemplateGenerator.PAGE_HEIGHT
            - IdmlTemplateGenerator.MARGIN_TOP - IdmlTemplateGenerator.MARGIN_BOTTOM;
    /** Full text-area height is available (no reserved safety margin held back). */
    static final double SAFETY_MARGIN = 0;
    static final double CAPACITY = PAGE_CONTENT_HEIGHT - SAFETY_MARGIN;
    /** Maximum common extra inter-question gap (retained for compatibility/tests). */
    static final double MAX_COMMON_EXTRA_GAP = 18.0;
    /** Maximum local delta above common gap when only inter-question gaps are adjusted. */
    static final double MAX_LOCAL_GAP_DELTA = 6.0;
    /** Upper bounds (points) allowing sparse pages (e.g. 2-3 questions) to fill the full text area cleanly. */
    static final double MAX_EXTRA_BETWEEN_OPTIONS = 48.0;
    static final double MAX_EXTRA_AFTER_QUESTION = 60.0;
    static final double MAX_EXTRA_AFTER_OPTIONS = 96.0;
    /** Proportional distribution weights: increased option spacing while preserving visual hierarchy. */
    private static final double WEIGHT_BETWEEN_OPTIONS = 1.4;
    private static final double WEIGHT_AFTER_QUESTION = 1.65;
    private static final double WEIGHT_AFTER_OPTIONS = 2.35;
    /** If the last page/column has only 1 question or is below this fill ratio, avoid over-stretching it. */
    private static final double UNDERFILLED_TAIL_RATIO = 0.25;

    /** Controls which spacing dimensions the planner may auto-adjust and per-question baselines/locks. */
    public record SpacingOptions(
            List<Integer> optionGapCounts,
            List<Double> baseAfterQuestions,
            double baseBetweenOptions,
            boolean allowAutoAfterQuestion,
            boolean allowAutoAfterOptions,
            boolean allowAutoBetweenOptions,
            List<Boolean> lockAfterQuestion,
            List<Boolean> lockAfterOptions
    ) {
    }

    /** Per-page layout and utilization metrics exposed to Check layout / Preview. */
    public record PageMetrics(
            int pageNumber,
            int questionCount,
            double availableHeight,
            double occupiedHeight,
            double remainingHeight,
            double minimumLineSpacing,
            double actualLineSpacing,
            double interQuestionSpacing,
            double questionToOptionSpacing,
            double betweenOptionsSpacing,
            int adjustableGaps,
            double utilizationPercent,
            double overflow
    ) {
        public PageMetrics(int pageNumber, int questionCount, double availableHeight, double occupiedHeight,
                           double remainingHeight, double minimumLineSpacing, double actualLineSpacing,
                           double interQuestionSpacing, int adjustableGaps, double utilizationPercent, double overflow) {
            this(pageNumber, questionCount, availableHeight, occupiedHeight, remainingHeight, minimumLineSpacing,
                    actualLineSpacing, interQuestionSpacing, 0.0, 0.0, adjustableGaps, utilizationPercent, overflow);
        }
    }

    /** Complete balanced pagination plan + per-question extra gaps + page metrics. */
    public record BalancedPlan(
            List<Integer> questionsPerPage,
            List<Double> extraGapByQuestion,
            List<Double> extraAfterQuestionByQuestion,
            List<Double> extraBetweenOptionsByQuestion,
            List<PageMetrics> pageMetrics,
            double commonExtraGap
    ) {
        public BalancedPlan(List<Integer> questionsPerPage, List<Double> extraGapByQuestion,
                            List<PageMetrics> pageMetrics, double commonExtraGap) {
            this(questionsPerPage, extraGapByQuestion,
                    Collections.nCopies(extraGapByQuestion.size(), 0.0),
                    Collections.nCopies(extraGapByQuestion.size(), 0.0),
                    pageMetrics, commonExtraGap);
        }
    }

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

    /** Whether two equal/paired columns fit cleanly inside CAPACITY when aligned row-by-row (Q1==Q5, Q2==Q6...). */
    static boolean fitsTwoColumnsPaired(List<Double> heights, double gap) {
        int n = heights.size();
        if (n <= 1) {
            return true;
        }
        int left = (n + 1) / 2;
        return fitsPairedSplit(heights, left, gap);
    }

    private static boolean fitsPairedSplit(List<Double> heights, int left, double gap) {
        int n = heights.size();
        int right = n - left;
        if (left < right) {
            return false;
        }
        double pairedSum = 0.0;
        for (int r = 0; r < left; r++) {
            double hL = heights.get(r);
            double hR = r < right ? heights.get(left + r) : 0.0;
            pairedSum += Math.max(hL, hR);
        }
        pairedSum += Math.max(0, left - 1) * gap;
        return pairedSum <= CAPACITY;
    }

    static int twoColumnLeftCount(List<Double> heights, double gap) {
        int n = heights.size();
        if (n >= 4 && n % 2 == 0 && fitsPairedSplit(heights, n / 2, gap)) {
            return n / 2;
        }
        return IdmlTemplateGenerator.leftColumnCountForPage(heights);
    }

    /** Greedy two-column planner respecting paired row capacity so aligned left/right questions never overflow. */
    private static List<Integer> planPairedTwoColumns(List<Double> heights, List<Integer> groupKeys, double gap) {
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
            if (!page.isEmpty() && !fitsTwoColumnsPaired(with, gap)) {
                if (fitsTwoColumnsPaired(group, gap) || !wholeGroup) {
                    pages.add(page.size());
                    page = new ArrayList<>();
                    continue;
                }
            }
            if (wholeGroup && !fitsTwoColumnsPaired(group, gap)) {
                splitGroup = key;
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

    private record Block(int start, int count, double heightSum) {
    }

    private record Segment(int start, int count, double baseUsed, boolean isTail) {
        int gaps() {
            return Math.max(0, count - 1);
        }
    }

    /**
     * Computes a globally balanced page distribution (unless {@code fixedPattern} is provided) and
     * distributes unused vertical height evenly across inter-question gaps.
     */
    static BalancedPlan planBalanced(List<Double> heights, List<Integer> groupKeys, double baseGap,
                                     double baseVisualGap, boolean twoColumns, List<Integer> fixedPattern,
                                     double actualLineSpacing, boolean allowAutoSpacing) {
        int n = heights.size();
        SpacingOptions options = new SpacingOptions(
                Collections.nCopies(n, 3),
                Collections.nCopies(n, 13.0),
                0.0,
                allowAutoSpacing,
                allowAutoSpacing,
                allowAutoSpacing,
                Collections.nCopies(n, false),
                Collections.nCopies(n, false)
        );
        return planBalanced(heights, groupKeys, baseGap, baseVisualGap, twoColumns, fixedPattern, actualLineSpacing, options);
    }

    /**
     * Computes a globally balanced page distribution (unless {@code fixedPattern} is provided) and
     * distributes unused vertical height proportionally across inter-option, question-to-option,
     * and inter-question gaps while keeping visual proportions natural across pages.
     */
    static BalancedPlan planBalanced(List<Double> heights, List<Integer> groupKeys, double baseGap,
                                     double baseVisualGap, boolean twoColumns, List<Integer> fixedPattern,
                                     double actualLineSpacing, SpacingOptions spacingOptions) {
        return planBalanced(heights, groupKeys, baseGap, baseVisualGap, twoColumns, fixedPattern,
                actualLineSpacing, spacingOptions, 0);
    }

    static BalancedPlan planBalanced(List<Double> heights, List<Integer> groupKeys, double baseGap,
                                     double baseVisualGap, boolean twoColumns, List<Integer> fixedPattern,
                                     double actualLineSpacing, SpacingOptions spacingOptions, int targetPages) {
        int n = heights.size();
        if (n == 0) {
            return new BalancedPlan(List.of(), List.of(), List.of(), List.of(), List.of(), 0.0);
        }

        boolean hasFixed = fixedPattern != null && !fixedPattern.isEmpty()
                && fixedPattern.stream().mapToInt(Integer::intValue).sum() == n
                && (targetPages <= 0 || fixedPattern.size() == targetPages);
        List<Integer> pages;
        if (hasFixed && !patternHasOverflow(heights, fixedPattern, baseGap, twoColumns)) {
            pages = List.copyOf(fixedPattern);
        } else {
            List<Block> blocks = buildAtomicBlocks(heights, groupKeys, baseGap, twoColumns);
            List<Integer> balanced = null;
            if (targetPages > 0 && blocks.size() >= targetPages) {
                if (targetPages == 1) {
                    boolean fitsOne = twoColumns
                            ? fitsTwoColumns(heights, baseGap)
                            : (sum(heights) + Math.max(0, n - 1) * baseGap <= CAPACITY);
                    if (fitsOne) {
                        balanced = List.of(n);
                    }
                } else {
                    balanced = balanceBlocks(heights, blocks, targetPages, baseGap, twoColumns);
                }
            }
            if (balanced == null && hasFixed && blocks.size() >= fixedPattern.size()) {
                balanced = balanceBlocks(heights, blocks, fixedPattern.size(), baseGap, twoColumns);
            }
            if (balanced != null) {
                pages = balanced;
            } else {
                List<Integer> greedy = twoColumns
                        ? planTwoColumns(heights, groupKeys, baseGap)
                        : plan(heights, groupKeys, baseGap);
                balanced = balanceBlocks(heights, blocks, greedy.size(), baseGap, twoColumns);
                pages = balanced != null ? balanced : greedy;
            }
        }

        List<Double> extraAfterOptions = new ArrayList<>(Collections.nCopies(n, 0.0));
        List<Double> extraAfterQuestion = new ArrayList<>(Collections.nCopies(n, 0.0));
        List<Double> extraBetweenOptions = new ArrayList<>(Collections.nCopies(n, 0.0));
        double commonExtra = 0.0;

        boolean anyAuto = spacingOptions.allowAutoAfterOptions()
                || spacingOptions.allowAutoAfterQuestion()
                || spacingOptions.allowAutoBetweenOptions();

        if (anyAuto) {
            if (twoColumns) {
                commonExtra = applyTwoColumnPairedSpacing(
                        heights, pages, baseGap, spacingOptions, extraBetweenOptions, extraAfterQuestion, extraAfterOptions);
            } else {
                List<Segment> segments = buildSegments(heights, pages, baseGap, false);
                commonExtra = distributeSegments(segments, spacingOptions, extraBetweenOptions, extraAfterQuestion, extraAfterOptions);
            }
        }

        List<PageMetrics> metrics = computeMetrics(
                heights, pages, extraAfterOptions, extraAfterQuestion, extraBetweenOptions,
                spacingOptions, baseGap, baseVisualGap, twoColumns, actualLineSpacing);
        return new BalancedPlan(pages, extraAfterOptions, extraAfterQuestion, extraBetweenOptions, metrics, commonExtra);
    }

    private static double distributeSegments(List<Segment> segments, SpacingOptions spacingOptions,
                                             List<Double> extraBetweenOptions, List<Double> extraAfterQuestion,
                                             List<Double> extraAfterOptions) {
        double commonExtra = 0.0;
        List<double[]> segDeltas = new ArrayList<>(segments.size());
        List<Double> nonTailInter = new ArrayList<>();
        List<Double> nonTailAfterQ = new ArrayList<>();
        List<Double> nonTailBetween = new ArrayList<>();

        for (Segment seg : segments) {
            double remaining = CAPACITY - 0.01 - seg.baseUsed();
            if (remaining <= 0 || (seg.isTail() && (seg.count() <= 1 || seg.baseUsed() / CAPACITY < UNDERFILLED_TAIL_RATIO))) {
                segDeltas.add(null);
                continue;
            }
            int[] counts = adjustableCounts(seg, spacingOptions);
            double[] deltas = distributeSegmentSpace(remaining, counts[0], counts[1], counts[2]);
            segDeltas.add(deltas);
            if (counts[0] > 0) nonTailBetween.add(deltas[0]);
            if (counts[1] > 0) nonTailAfterQ.add(deltas[1]);
            if (counts[2] > 0) nonTailInter.add(deltas[2]);
        }

        double[] typical = new double[]{
                median(nonTailBetween),
                median(nonTailAfterQ),
                median(nonTailInter)
        };
        if (!nonTailInter.isEmpty()) {
            double minInter = nonTailInter.stream().mapToDouble(Double::doubleValue).min().orElse(0.0);
            commonExtra = floorQuarter(Math.min(MAX_COMMON_EXTRA_GAP, minInter));
        }

        for (int s = 0; s < segments.size(); s++) {
            Segment seg = segments.get(s);
            double remaining = CAPACITY - 0.01 - seg.baseUsed();
            if (remaining <= 0) {
                continue;
            }
            int[] counts = adjustableCounts(seg, spacingOptions);
            double[] deltas = segDeltas.get(s);
            if (deltas == null) {
                deltas = applyTypicalCapped(remaining, counts[0], counts[1], counts[2], typical);
            }
            applySegmentDeltas(seg, spacingOptions, deltas, extraBetweenOptions, extraAfterQuestion, extraAfterOptions);
        }
        return commonExtra;
    }

    /**
     * Pairs left and right questions row-by-row (Q1 with Q5, Q2 with Q6, ...) on two-column pages so
     * horizontally aligned questions keep identical height without stretching sparse right columns.
     * Falls back per-page to independent columns if a tall group makes row-pairing exceed CAPACITY.
     */
    private static double applyTwoColumnPairedSpacing(List<Double> heights, List<Integer> pages, double baseGap,
                                                      SpacingOptions opts, List<Double> extraBetweenOptions,
                                                      List<Double> extraAfterQuestion, List<Double> extraAfterOptions) {
        record PairedPage(int from, int leftCount, int rightCount, double[] rowBase, double baseUsed,
                          int[] ctrlIdx, int[] optGaps, boolean[] hasQGap, boolean[] hasInterGap, boolean isTail) {
        }
        List<PairedPage> pairedPages = new ArrayList<>();
        List<Segment> fallbackSegments = new ArrayList<>();
        List<Double> nonTailInter = new ArrayList<>();
        List<Double> nonTailAfterQ = new ArrayList<>();
        List<Double> nonTailBetween = new ArrayList<>();

        int from = 0;
        for (int p = 0; p < pages.size(); p++) {
            int count = pages.get(p);
            boolean lastPage = (p == pages.size() - 1);
            int leftCount = twoColumnLeftCount(heights.subList(from, from + count), baseGap);
            int rightCount = count - leftCount;
            if (leftCount != rightCount || leftCount == 0) {
                double leftUsed = sum(heights.subList(from, from + leftCount)) + Math.max(0, leftCount - 1) * baseGap;
                fallbackSegments.add(new Segment(from, leftCount, leftUsed, lastPage && rightCount == 0));
                if (rightCount > 0) {
                    double rightUsed = sum(heights.subList(from + leftCount, from + count)) + Math.max(0, rightCount - 1) * baseGap;
                    fallbackSegments.add(new Segment(from + leftCount, rightCount, rightUsed, lastPage));
                }
                from += count;
                continue;
            }
            double[] rowBase = new double[leftCount];
            int[] ctrlIdx = new int[leftCount];
            int[] rowOptGaps = new int[leftCount];
            boolean[] rowQGap = new boolean[leftCount];
            boolean[] rowInterGap = new boolean[leftCount];
            double rowSum = 0.0;
            for (int r = 0; r < leftCount; r++) {
                int lIdx = from + r;
                int rIdx = r < rightCount ? from + leftCount + r : -1;
                double hL = heights.get(lIdx);
                double hR = rIdx >= 0 ? heights.get(rIdx) : 0.0;
                rowBase[r] = Math.max(hL, hR);
                rowSum += rowBase[r];
                int cIdx = (rIdx >= 0 && hR > hL) ? rIdx : lIdx;
                ctrlIdx[r] = cIdx;
                rowOptGaps[r] = opts.allowAutoBetweenOptions() ? Math.max(0, opts.optionGapCounts().get(cIdx)) : 0;
                rowQGap[r] = opts.allowAutoAfterQuestion() && !Boolean.TRUE.equals(opts.lockAfterQuestion().get(cIdx));
                rowInterGap[r] = r < leftCount - 1 && opts.allowAutoAfterOptions()
                        && !Boolean.TRUE.equals(opts.lockAfterOptions().get(cIdx));
            }
            double pairedUsed = rowSum + Math.max(0, leftCount - 1) * baseGap;
            if (pairedUsed > CAPACITY) {
                double leftUsed = sum(heights.subList(from, from + leftCount)) + Math.max(0, leftCount - 1) * baseGap;
                fallbackSegments.add(new Segment(from, leftCount, leftUsed, lastPage && rightCount == 0));
                if (rightCount > 0) {
                    double rightUsed = sum(heights.subList(from + leftCount, from + count)) + Math.max(0, rightCount - 1) * baseGap;
                    fallbackSegments.add(new Segment(from + leftCount, rightCount, rightUsed, lastPage));
                }
                from += count;
                continue;
            }
            pairedPages.add(new PairedPage(from, leftCount, rightCount, rowBase, pairedUsed,
                    ctrlIdx, rowOptGaps, rowQGap, rowInterGap, lastPage));
            from += count;
        }

        double commonExtra = 0.0;
        if (!fallbackSegments.isEmpty()) {
            commonExtra = distributeSegments(fallbackSegments, opts, extraBetweenOptions, extraAfterQuestion, extraAfterOptions);
        }

        List<double[]> deltasList = new ArrayList<>(pairedPages.size());
        for (PairedPage pp : pairedPages) {
            double remaining = CAPACITY - 0.01 - pp.baseUsed();
            if (remaining <= 0 || (pp.isTail() && (pp.leftCount() <= 1 || pp.baseUsed() / CAPACITY < UNDERFILLED_TAIL_RATIO))) {
                deltasList.add(null);
                continue;
            }
            int optGaps = 0, qGaps = 0, interGaps = 0;
            for (int r = 0; r < pp.leftCount(); r++) {
                optGaps += pp.optGaps()[r];
                if (pp.hasQGap()[r]) qGaps++;
                if (pp.hasInterGap()[r]) interGaps++;
            }
            double[] deltas = distributeSegmentSpace(remaining, optGaps, qGaps, interGaps);
            deltasList.add(deltas);
            if (optGaps > 0) nonTailBetween.add(deltas[0]);
            if (qGaps > 0) nonTailAfterQ.add(deltas[1]);
            if (interGaps > 0) nonTailInter.add(deltas[2]);
        }

        double[] typical = new double[]{
                median(nonTailBetween),
                median(nonTailAfterQ),
                median(nonTailInter)
        };
        if (!nonTailInter.isEmpty()) {
            double minInter = nonTailInter.stream().mapToDouble(Double::doubleValue).min().orElse(0.0);
            double pairedCommon = floorQuarter(Math.min(MAX_COMMON_EXTRA_GAP, minInter));
            commonExtra = fallbackSegments.isEmpty() ? pairedCommon : Math.min(commonExtra, pairedCommon);
        }

        for (int i = 0; i < pairedPages.size(); i++) {
            PairedPage pp = pairedPages.get(i);
            double remaining = CAPACITY - 0.01 - pp.baseUsed();
            int optGaps = 0, qGaps = 0, interGaps = 0;
            for (int r = 0; r < pp.leftCount(); r++) {
                optGaps += pp.optGaps()[r];
                if (pp.hasQGap()[r]) qGaps++;
                if (pp.hasInterGap()[r]) interGaps++;
            }
            double[] deltas = deltasList.get(i);
            if (deltas == null) {
                deltas = remaining > 0
                        ? applyTypicalCapped(remaining, optGaps, qGaps, interGaps, typical)
                        : new double[]{0.0, 0.0, 0.0};
            }
            for (int r = 0; r < pp.leftCount(); r++) {
                double targetContent = pp.rowBase()[r]
                        + deltas[0] * pp.optGaps()[r]
                        + (pp.hasQGap()[r] ? deltas[1] : 0.0);
                double rowInter = pp.hasInterGap()[r] ? deltas[2] : 0.0;
                int lIdx = pp.from() + r;
                applyMatchedQuestionSpacing(lIdx, heights.get(lIdx), targetContent,
                        r < pp.leftCount() - 1 ? rowInter : 0.0, opts,
                        extraBetweenOptions, extraAfterQuestion, extraAfterOptions);
                if (r < pp.rightCount()) {
                    int rIdx = pp.from() + pp.leftCount() + r;
                    applyMatchedQuestionSpacing(rIdx, heights.get(rIdx), targetContent,
                            r < pp.rightCount() - 1 ? rowInter : 0.0, opts,
                            extraBetweenOptions, extraAfterQuestion, extraAfterOptions);
                }
            }
        }
        return commonExtra;
    }

    private static void applyMatchedQuestionSpacing(int idx, double baseHeight, double targetContent,
                                                    double interGap, SpacingOptions opts,
                                                    List<Double> extraBetweenOptions,
                                                    List<Double> extraAfterQuestion,
                                                    List<Double> extraAfterOptions) {
        double needInside = Math.max(0.0, targetContent - baseHeight);
        if (needInside > 0) {
            int optGaps = opts.allowAutoBetweenOptions() ? Math.max(0, opts.optionGapCounts().get(idx)) : 0;
            boolean canQ = opts.allowAutoAfterQuestion() && !Boolean.TRUE.equals(opts.lockAfterQuestion().get(idx));
            double weightSum = optGaps * WEIGHT_BETWEEN_OPTIONS + (canQ ? WEIGHT_AFTER_QUESTION : 0.0);
            double dBetween = 0.0;
            double dAfterQ = 0.0;
            double budget = needInside;
            if (weightSum > 0) {
                double step = budget / weightSum;
                if (optGaps > 0) {
                    dBetween = Math.min(floorQuarter(step * WEIGHT_BETWEEN_OPTIONS), floorQuarter(budget / optGaps));
                    budget -= dBetween * optGaps;
                }
                if (canQ) {
                    dAfterQ = Math.min(floorQuarter(step * WEIGHT_AFTER_QUESTION), floorQuarter(budget));
                    budget -= dAfterQ;
                }
                while (budget >= 0.25) {
                    if (canQ && (optGaps == 0 || (dAfterQ / WEIGHT_AFTER_QUESTION) <= (dBetween / WEIGHT_BETWEEN_OPTIONS))) {
                        dAfterQ += 0.25;
                        budget -= 0.25;
                    } else if (optGaps > 0 && 0.25 * optGaps <= budget + 1e-9) {
                        dBetween += 0.25;
                        budget -= 0.25 * optGaps;
                    } else if (canQ) {
                        dAfterQ += 0.25;
                        budget -= 0.25;
                    } else {
                        break;
                    }
                }
            }
            if (dBetween > 0) {
                extraBetweenOptions.set(idx, dBetween);
            }
            if (dAfterQ > 0) {
                extraAfterQuestion.set(idx, dAfterQ);
            }
        }
        if (interGap > 0 && opts.allowAutoAfterOptions() && !Boolean.TRUE.equals(opts.lockAfterOptions().get(idx))) {
            extraAfterOptions.set(idx, interGap);
        }
    }

    private static int[] adjustableCounts(Segment seg, SpacingOptions opts) {
        int optGaps = 0;
        int qGaps = 0;
        int interGaps = 0;
        for (int j = 0; j < seg.count(); j++) {
            int idx = seg.start() + j;
            if (opts.allowAutoBetweenOptions()) {
                optGaps += Math.max(0, opts.optionGapCounts().get(idx));
            }
            if (opts.allowAutoAfterQuestion() && !Boolean.TRUE.equals(opts.lockAfterQuestion().get(idx))) {
                qGaps++;
            }
            if (j < seg.count() - 1 && opts.allowAutoAfterOptions() && !Boolean.TRUE.equals(opts.lockAfterOptions().get(idx))) {
                interGaps++;
            }
        }
        return new int[]{optGaps, qGaps, interGaps};
    }

    private static double[] distributeSegmentSpace(double remaining, int optGaps, int qGaps, int interGaps) {
        int[] counts = new int[]{optGaps, qGaps, interGaps};
        double[] weights = new double[]{WEIGHT_BETWEEN_OPTIONS, WEIGHT_AFTER_QUESTION, WEIGHT_AFTER_OPTIONS};
        double[] caps = new double[]{MAX_EXTRA_BETWEEN_OPTIONS, MAX_EXTRA_AFTER_QUESTION, MAX_EXTRA_AFTER_OPTIONS};
        double[] deltas = new double[]{0.0, 0.0, 0.0};
        double budget = remaining;

        for (int pass = 0; pass < 4 && budget >= 0.25; pass++) {
            double weightSum = 0.0;
            for (int b = 0; b < 3; b++) {
                if (counts[b] > 0 && deltas[b] < caps[b]) {
                    weightSum += counts[b] * weights[b];
                }
            }
            if (weightSum <= 0) {
                break;
            }
            double step = budget / weightSum;
            boolean progressed = false;
            for (int b = 0; b < 3; b++) {
                if (counts[b] <= 0 || deltas[b] >= caps[b]) {
                    continue;
                }
                double rawAdd = Math.min(caps[b] - deltas[b], step * weights[b]);
                double maxAffordable = floorQuarter(budget / counts[b]);
                double add = Math.min(floorQuarter(rawAdd), maxAffordable);
                if (add > 0) {
                    deltas[b] += add;
                    budget -= add * counts[b];
                    progressed = true;
                }
            }
            if (!progressed) {
                break;
            }
        }

        // Fill any remaining quarter-point slack smoothly while keeping ratios balanced.
        while (budget >= 0.25) {
            int best = -1;
            double bestRatio = Double.POSITIVE_INFINITY;
            for (int b = 0; b < 3; b++) {
                if (counts[b] > 0 && deltas[b] + 0.25 <= caps[b] && 0.25 * counts[b] <= budget + 1e-9) {
                    double ratio = deltas[b] / weights[b];
                    if (ratio < bestRatio) {
                        bestRatio = ratio;
                        best = b;
                    }
                }
            }
            if (best < 0) {
                break;
            }
            deltas[best] += 0.25;
            budget -= 0.25 * counts[best];
        }
        return deltas;
    }

    private static double[] applyTypicalCapped(double remaining, int optGaps, int qGaps, int interGaps, double[] typical) {
        double[] fallback = distributeSegmentSpace(remaining, optGaps, qGaps, interGaps);
        double[] target = new double[]{
                typical[0] > 0 ? Math.min(typical[0], fallback[0]) : Math.min(2.0, fallback[0]),
                typical[1] > 0 ? Math.min(typical[1], fallback[1]) : Math.min(4.0, fallback[1]),
                typical[2] > 0 ? Math.min(typical[2], fallback[2]) : Math.min(8.0, fallback[2])
        };
        double used = target[0] * optGaps + target[1] * qGaps + target[2] * interGaps;
        if (used <= remaining + 1e-9) {
            return target;
        }
        double scale = remaining / used;
        return new double[]{
                floorQuarter(target[0] * scale),
                floorQuarter(target[1] * scale),
                floorQuarter(target[2] * scale)
        };
    }

    private static void applySegmentDeltas(Segment seg, SpacingOptions opts, double[] deltas,
                                           List<Double> extraBetweenOptions, List<Double> extraAfterQuestion,
                                           List<Double> extraAfterOptions) {
        for (int j = 0; j < seg.count(); j++) {
            int idx = seg.start() + j;
            if (opts.allowAutoBetweenOptions() && deltas[0] > 0 && opts.optionGapCounts().get(idx) > 0) {
                extraBetweenOptions.set(idx, deltas[0]);
            }
            if (opts.allowAutoAfterQuestion() && deltas[1] > 0 && !Boolean.TRUE.equals(opts.lockAfterQuestion().get(idx))) {
                extraAfterQuestion.set(idx, deltas[1]);
            }
            if (j < seg.count() - 1 && opts.allowAutoAfterOptions() && deltas[2] > 0
                    && !Boolean.TRUE.equals(opts.lockAfterOptions().get(idx))) {
                extraAfterOptions.set(idx, deltas[2]);
            }
        }
    }

    private static double median(List<Double> values) {
        if (values.isEmpty()) {
            return 0.0;
        }
        List<Double> sorted = new ArrayList<>(values);
        Collections.sort(sorted);
        int mid = sorted.size() / 2;
        if (sorted.size() % 2 == 1) {
            return sorted.get(mid);
        }
        return floorQuarter((sorted.get(mid - 1) + sorted.get(mid)) / 2.0);
    }

    private static boolean patternHasOverflow(List<Double> heights, List<Integer> pattern,
                                              double baseGap, boolean twoColumns) {
        int from = 0;
        for (int count : pattern) {
            if (count > 1) {
                List<Double> sub = heights.subList(from, from + count);
                boolean fits = twoColumns
                        ? fitsTwoColumnsForPage(sub, baseGap)
                        : (sum(sub) + (count - 1) * baseGap <= CAPACITY);
                if (!fits) {
                    return true;
                }
            }
            from += count;
        }
        return false;
    }

    private static List<Block> buildAtomicBlocks(List<Double> heights, List<Integer> groupKeys,
                                                 double baseGap, boolean twoColumns) {
        List<Block> blocks = new ArrayList<>();
        int i = 0;
        while (i < heights.size()) {
            int end = groupEnd(groupKeys, i);
            int count = end - i;
            if (count == 1) {
                blocks.add(new Block(i, 1, heights.get(i)));
                i = end;
                continue;
            }
            List<Double> groupHeights = heights.subList(i, end);
            boolean fitsWhole = twoColumns
                    ? fitsTwoColumns(groupHeights, baseGap)
                    : (sum(groupHeights) + (count - 1) * baseGap <= CAPACITY);
            if (fitsWhole) {
                blocks.add(new Block(i, count, sum(groupHeights)));
                i = end;
            } else {
                for (int j = i; j < end; j++) {
                    blocks.add(new Block(j, 1, heights.get(j)));
                }
                i = end;
            }
        }
        return blocks;
    }

    /** Whether a two-column page fits: when left/right have equal halves, verifies row-paired fit; otherwise independent columns. */
    static boolean fitsTwoColumnsForPage(List<Double> heights, double gap) {
        int n = heights.size();
        if (n >= 4 && n % 2 == 0) {
            return fitsPairedSplit(heights, n / 2, gap) || fitsTwoColumns(heights, gap);
        }
        return fitsTwoColumns(heights, gap);
    }

    private static List<Integer> balanceBlocks(List<Double> heights, List<Block> blocks, int pageCount,
                                               double baseGap, boolean twoColumns) {
        int m = blocks.size();
        int n = heights.size();
        if (pageCount <= 1 || m < pageCount) {
            return null;
        }
        int[] blockStartQ = new int[m + 1];
        double[] prefixH = new double[m + 1];
        for (int b = 0; b < m; b++) {
            blockStartQ[b + 1] = blockStartQ[b] + blocks.get(b).count();
            prefixH[b + 1] = prefixH[b] + blocks.get(b).heightSum();
        }

        double totalOccupied = twoColumns
                ? prefixH[m]
                : prefixH[m] + (n - pageCount) * baseGap;
        double targetH = totalOccupied / pageCount;
        double targetK = n / (double) pageCount;

        double inf = Double.POSITIVE_INFINITY;
        double[][] dp = new double[pageCount + 1][m + 1];
        int[][] cut = new int[pageCount + 1][m + 1];
        for (double[] row : dp) {
            java.util.Arrays.fill(row, inf);
        }
        dp[0][0] = 0.0;

        for (int p = 1; p <= pageCount; p++) {
            int maxEnd = m - (pageCount - p);
            for (int end = p; end <= maxEnd; end++) {
                for (int prev = p - 1; prev < end; prev++) {
                    if (!Double.isFinite(dp[p - 1][prev])) {
                        continue;
                    }
                    int qFrom = blockStartQ[prev];
                    int qTo = blockStartQ[end];
                    int qCount = qTo - qFrom;
                    double rawH = prefixH[end] - prefixH[prev];
                    double pageH;
                    boolean fits;
                    if (twoColumns) {
                        List<Double> sub = heights.subList(qFrom, qTo);
                        fits = qCount == 1 || fitsTwoColumns(sub, baseGap);
                        pageH = rawH;
                    } else {
                        pageH = rawH + (qCount - 1) * baseGap;
                        fits = qCount == 1 || pageH <= CAPACITY;
                    }
                    if (!fits) {
                        continue;
                    }
                    double diffH = pageH - targetH;
                    double diffK = qCount - targetK;
                    double cost = dp[p - 1][prev] + diffH * diffH + 0.5 * diffK * diffK;
                    if (cost <= dp[p][end] + 1e-9) {
                        dp[p][end] = cost;
                        cut[p][end] = prev;
                    }
                }
            }
        }

        if (!Double.isFinite(dp[pageCount][m])) {
            return null;
        }
        int[] sizes = new int[pageCount];
        int cur = m;
        for (int p = pageCount; p >= 1; p--) {
            int prev = cut[p][cur];
            sizes[p - 1] = blockStartQ[cur] - blockStartQ[prev];
            cur = prev;
        }
        List<Integer> out = new ArrayList<>(pageCount);
        for (int s : sizes) {
            out.add(s);
        }
        return out;
    }

    private static List<Segment> buildSegments(List<Double> heights, List<Integer> pages,
                                               double baseGap, boolean twoColumns) {
        List<Segment> segments = new ArrayList<>();
        int from = 0;
        for (int p = 0; p < pages.size(); p++) {
            int count = pages.get(p);
            boolean lastPage = (p == pages.size() - 1);
            if (!twoColumns) {
                double used = sum(heights.subList(from, from + count)) + Math.max(0, count - 1) * baseGap;
                segments.add(new Segment(from, count, used, lastPage));
            } else {
                int leftCount = twoColumnLeftCount(heights.subList(from, from + count), baseGap);
                int rightCount = count - leftCount;
                double leftUsed = sum(heights.subList(from, from + leftCount)) + Math.max(0, leftCount - 1) * baseGap;
                segments.add(new Segment(from, leftCount, leftUsed, lastPage && rightCount == 0));
                if (rightCount > 0) {
                    double rightUsed = sum(heights.subList(from + leftCount, from + count))
                            + Math.max(0, rightCount - 1) * baseGap;
                    segments.add(new Segment(from + leftCount, rightCount, rightUsed, lastPage));
                }
            }
            from += count;
        }
        return segments;
    }

    private static List<PageMetrics> computeMetrics(List<Double> heights, List<Integer> pages,
                                                    List<Double> extraAfterOptions, List<Double> extraAfterQuestion,
                                                    List<Double> extraBetweenOptions, SpacingOptions spacingOptions,
                                                    double baseGap, double baseVisualGap, boolean twoColumns,
                                                    double actualLineSpacing) {
        List<PageMetrics> result = new ArrayList<>(pages.size());
        int from = 0;
        for (int p = 0; p < pages.size(); p++) {
            int count = pages.get(p);
            double occupied;
            int adjustableGaps;
            double totalExtraInter = 0.0;
            double totalAfterQ = 0.0;
            double totalBetweenOpts = 0.0;
            for (int i = 0; i < count; i++) {
                int qIdx = from + i;
                totalAfterQ += spacingOptions.baseAfterQuestions().get(qIdx) + extraAfterQuestion.get(qIdx);
                totalBetweenOpts += spacingOptions.baseBetweenOptions() + extraBetweenOptions.get(qIdx);
            }
            if (!twoColumns) {
                occupied = sum(heights.subList(from, from + count)) + Math.max(0, count - 1) * baseGap;
                for (int i = 0; i < count; i++) {
                    int qIdx = from + i;
                    double extraInter = extraAfterOptions.get(qIdx);
                    double extraQ = extraAfterQuestion.get(qIdx);
                    double extraOpt = extraBetweenOptions.get(qIdx) * Math.max(0, spacingOptions.optionGapCounts().get(qIdx));
                    occupied += extraInter + extraQ + extraOpt;
                    totalExtraInter += extraInter;
                }
                adjustableGaps = Math.max(0, count - 1);
            } else {
                int leftCount = twoColumnLeftCount(heights.subList(from, from + count), baseGap);
                int rightCount = count - leftCount;
                double leftUsed = sum(heights.subList(from, from + leftCount)) + Math.max(0, leftCount - 1) * baseGap;
                for (int i = 0; i < leftCount; i++) {
                    int qIdx = from + i;
                    double extraInter = extraAfterOptions.get(qIdx);
                    double extraQ = extraAfterQuestion.get(qIdx);
                    double extraOpt = extraBetweenOptions.get(qIdx) * Math.max(0, spacingOptions.optionGapCounts().get(qIdx));
                    leftUsed += extraInter + extraQ + extraOpt;
                    totalExtraInter += extraInter;
                }
                double rightUsed = rightCount > 0
                        ? sum(heights.subList(from + leftCount, from + count)) + Math.max(0, rightCount - 1) * baseGap
                        : 0.0;
                for (int i = leftCount; i < count; i++) {
                    int qIdx = from + i;
                    double extraInter = extraAfterOptions.get(qIdx);
                    double extraQ = extraAfterQuestion.get(qIdx);
                    double extraOpt = extraBetweenOptions.get(qIdx) * Math.max(0, spacingOptions.optionGapCounts().get(qIdx));
                    rightUsed += extraInter + extraQ + extraOpt;
                    totalExtraInter += extraInter;
                }
                occupied = Math.max(leftUsed, rightUsed);
                adjustableGaps = Math.max(0, leftCount - 1) + Math.max(0, rightCount - 1);
            }
            double avgExtraInter = adjustableGaps > 0 ? totalExtraInter / adjustableGaps : 0.0;
            double avgAfterQ = count > 0 ? totalAfterQ / count : 0.0;
            double avgBetweenOpts = count > 0 ? totalBetweenOpts / count : 0.0;
            double remaining = PAGE_CONTENT_HEIGHT - occupied;
            double utilization = (occupied / PAGE_CONTENT_HEIGHT) * 100.0;
            double overflow = Math.max(0.0, occupied - PAGE_CONTENT_HEIGHT);
            result.add(new PageMetrics(
                    p + 1,
                    count,
                    round2(PAGE_CONTENT_HEIGHT),
                    round2(occupied),
                    round2(remaining),
                    IdmlTemplateGenerator.MIN_LINE_SPACING,
                    round2(actualLineSpacing),
                    round2(baseVisualGap + avgExtraInter),
                    round2(avgAfterQ),
                    round2(avgBetweenOpts),
                    adjustableGaps,
                    round2(utilization),
                    round2(overflow)
            ));
            from += count;
        }
        return result;
    }

    /** A swap of two question slots (0-based indices) to resolve page overflow without changing page counts. */
    public record QuestionSwap(int fromIndex, int toIndex) {
    }

    /**
     * Resolves overflowing pages by swapping tall swappable questions on overflowing pages with shorter
     * swappable questions on pages that have spare vertical capacity. Questions with {@code swapGroup.get(i) == null}
     * (e.g. passage/figure groups or heading anchors) stay in place; otherwise only questions sharing
     * the same {@code swapGroup} (e.g. {@code 0} for ungrouped, or section group number) may swap.
     */
    static List<QuestionSwap> rebalanceBySwapping(List<Double> heights, List<Integer> pages,
                                                  List<Integer> swapGroup, double baseGap, boolean twoColumns) {
        int n = heights.size();
        if (n == 0 || pages.isEmpty()) {
            return List.of();
        }
        List<Double> work = new ArrayList<>(heights);
        int pCount = pages.size();
        int[] pageStart = new int[pCount];
        int cursor = 0;
        for (int p = 0; p < pCount; p++) {
            pageStart[p] = cursor;
            cursor += pages.get(p);
        }

        List<QuestionSwap> swaps = new ArrayList<>();
        int maxIterations = Math.max(1, n * 2);
        for (int iter = 0; iter < maxIterations; iter++) {
            int worstPage = -1;
            double worstExcess = 0.0;
            for (int p = 0; p < pCount; p++) {
                double excess = pageExcess(work.subList(pageStart[p], pageStart[p] + pages.get(p)), baseGap, twoColumns);
                if (excess > worstExcess) {
                    worstExcess = excess;
                    worstPage = p;
                }
            }
            if (worstPage < 0) {
                break;
            }

            int oStart = pageStart[worstPage];
            int oEnd = oStart + pages.get(worstPage);

            int bestOverIdx = -1;
            int bestUnderIdx = -1;
            boolean bestResolves = false;
            double bestNewExcess = worstExcess;
            double bestRemainingAfter = Double.NEGATIVE_INFINITY;

            for (int uPage = 0; uPage < pCount; uPage++) {
                if (uPage == worstPage) {
                    continue;
                }
                int uStart = pageStart[uPage];
                int uEnd = uStart + pages.get(uPage);
                if (pageExcess(work.subList(uStart, uEnd), baseGap, twoColumns) > 0.0) {
                    continue;
                }
                for (int i = oStart; i < oEnd; i++) {
                    Integer groupI = swapGroup.get(i);
                    if (groupI == null) {
                        continue;
                    }
                    double hOver = work.get(i);
                    for (int j = uStart; j < uEnd; j++) {
                        if (!groupI.equals(swapGroup.get(j))) {
                            continue;
                        }
                        double hUnder = work.get(j);
                        if (hOver <= hUnder + 0.5) {
                            continue;
                        }
                        work.set(i, hUnder);
                        work.set(j, hOver);
                        double newUnderExcess = pageExcess(work.subList(uStart, uEnd), baseGap, twoColumns);
                        double newOverExcess = pageExcess(work.subList(oStart, oEnd), baseGap, twoColumns);
                        double underSpareAfter = pageSpare(work.subList(uStart, uEnd), baseGap, twoColumns);
                        work.set(i, hOver);
                        work.set(j, hUnder);

                        if (newUnderExcess > 0.0 || newOverExcess >= worstExcess - 0.5) {
                            continue;
                        }
                        boolean resolves = newOverExcess <= 0.0;
                        boolean better;
                        if (resolves && !bestResolves) {
                            better = true;
                        } else if (resolves && bestResolves) {
                            better = underSpareAfter > bestRemainingAfter;
                        } else if (!resolves && !bestResolves) {
                            better = newOverExcess < bestNewExcess - 0.01
                                    || (Math.abs(newOverExcess - bestNewExcess) <= 0.01 && underSpareAfter > bestRemainingAfter);
                        } else {
                            better = false;
                        }
                        if (better) {
                            bestOverIdx = i;
                            bestUnderIdx = j;
                            bestResolves = resolves;
                            bestNewExcess = newOverExcess;
                            bestRemainingAfter = underSpareAfter;
                        }
                    }
                }
            }

            if (bestOverIdx < 0) {
                boolean improvedOther = false;
                for (int p = 0; p < pCount && !improvedOther; p++) {
                    if (p == worstPage) {
                        continue;
                    }
                    double pExcess = pageExcess(work.subList(pageStart[p], pageStart[p] + pages.get(p)), baseGap, twoColumns);
                    if (pExcess <= 0.0) {
                        continue;
                    }
                    int pStart = pageStart[p];
                    int pEnd = pStart + pages.get(p);
                    for (int uPage = 0; uPage < pCount && !improvedOther; uPage++) {
                        if (uPage == p || pageExcess(work.subList(pageStart[uPage], pageStart[uPage] + pages.get(uPage)), baseGap, twoColumns) > 0.0) {
                            continue;
                        }
                        int uStart = pageStart[uPage];
                        int uEnd = uStart + pages.get(uPage);
                        for (int i = pStart; i < pEnd && !improvedOther; i++) {
                            Integer groupI = swapGroup.get(i);
                            if (groupI == null) continue;
                            for (int j = uStart; j < uEnd && !improvedOther; j++) {
                                if (!groupI.equals(swapGroup.get(j))) continue;
                                double hi = work.get(i), hj = work.get(j);
                                if (hi <= hj + 0.5) continue;
                                work.set(i, hj);
                                work.set(j, hi);
                                boolean ok = pageExcess(work.subList(uStart, uEnd), baseGap, twoColumns) <= 0.0
                                        && pageExcess(work.subList(pStart, pEnd), baseGap, twoColumns) < pExcess - 0.5;
                                if (ok) {
                                    swaps.add(new QuestionSwap(i, j));
                                    improvedOther = true;
                                } else {
                                    work.set(i, hi);
                                    work.set(j, hj);
                                }
                            }
                        }
                    }
                }
                if (!improvedOther) {
                    break;
                }
                continue;
            }

            double tmp = work.get(bestOverIdx);
            work.set(bestOverIdx, work.get(bestUnderIdx));
            work.set(bestUnderIdx, tmp);
            swaps.add(new QuestionSwap(bestOverIdx, bestUnderIdx));
        }
        return swaps;
    }

    private static double pageExcess(List<Double> pageHeights, double baseGap, boolean twoColumns) {
        if (pageHeights.size() <= 1) {
            return 0.0;
        }
        if (!twoColumns) {
            double used = sum(pageHeights) + (pageHeights.size() - 1) * baseGap;
            return Math.max(0.0, used - (CAPACITY - 0.05));
        }
        double used = 0.0;
        int inCol = 0;
        boolean right = false;
        for (double h : pageHeights) {
            double needed = used + (inCol > 0 ? baseGap : 0.0) + h;
            if (!right && inCol > 0 && needed > CAPACITY - 0.05) {
                right = true;
                used = h;
                inCol = 1;
            } else {
                used = needed;
                inCol++;
            }
        }
        return right && inCol > 1 ? Math.max(0.0, used - (CAPACITY - 0.05)) : 0.0;
    }

    private static double pageSpare(List<Double> pageHeights, double baseGap, boolean twoColumns) {
        if (!twoColumns) {
            double used = sum(pageHeights) + Math.max(0, pageHeights.size() - 1) * baseGap;
            return Math.max(0.0, (CAPACITY - 0.05) - used);
        }
        double used = 0.0;
        int inCol = 0;
        boolean right = false;
        for (double h : pageHeights) {
            double needed = used + (inCol > 0 ? baseGap : 0.0) + h;
            if (!right && inCol > 0 && needed > CAPACITY - 0.05) {
                right = true;
                used = h;
                inCol = 1;
            } else {
                used = needed;
                inCol++;
            }
        }
        return Math.max(0.0, (CAPACITY - 0.05) - used);
    }

    private static double sum(List<Double> values) {
        double total = 0.0;
        for (double v : values) {
            total += v;
        }
        return total;
    }

    private static double floorQuarter(double value) {
        return Math.floor(value * 4.0) / 4.0;
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }
}
