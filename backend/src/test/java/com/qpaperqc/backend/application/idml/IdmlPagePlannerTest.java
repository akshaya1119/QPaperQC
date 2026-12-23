package com.qpaperqc.backend.application.idml;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IdmlPagePlannerTest {

    @Test
    void shortQuestionsFillAPageBeyondTheOldFixedCount() {
        // 100 pt each: six fit in the 671.81 pt A4 usable capacity, where the Page Count Master said 4.
        List<Double> heights = Collections.nCopies(14, 100.0);
        assertThat(IdmlPagePlanner.plan(heights, null, 0)).containsExactly(6, 6, 2);
    }

    @Test
    void aLongQuestionMovesToTheNextPageInsteadOfOverflowing() {
        List<Double> heights = List.of(200.0, 200.0, 200.0, 150.0, 100.0);
        assertThat(IdmlPagePlanner.plan(heights, null, 0)).containsExactly(3, 2);
    }

    @Test
    void aPassageGroupThatWouldBeSplitStartsTheNextPage() {
        List<Double> heights = List.of(150.0, 150.0, 150.0, 100.0, 100.0, 100.0);
        List<Integer> groups = Arrays.asList(null, null, null, 7, 7, 7); // Q4–6 share a passage
        assertThat(IdmlPagePlanner.plan(heights, groups, 0)).containsExactly(3, 3);
    }

    @Test
    void aGroupTallerThanAPageIsPlacedQuestionByQuestion() {
        List<Double> heights = Collections.nCopies(8, 120.0);
        List<Integer> groups = Collections.nCopies(8, 3);
        assertThat(IdmlPagePlanner.plan(heights, groups, 0)).containsExactly(5, 3);
    }

    @Test
    void singleLanguageGapsCountTowardsThePage() {
        List<Double> heights = Collections.nCopies(7, 100.0);
        // On A4 (671.81 pt capacity): 6x100 + 5x10 = 650 <= 671.81, a 7th overflows to page 2.
        assertThat(IdmlPagePlanner.plan(heights, null, 10)).containsExactly(6, 1);
    }

    @Test
    void theEstimateMatchesTheMeasuredFormulaAndShrinksWithTheFont() {
        IdmlTemplateGenerator.Question q = new IdmlTemplateGenerator.Question("1", "What is the formula of ozone?",
                List.of("O₂", "CO₂", "H₂O", "O₃"), "ओज़ोन का सूत्र क्या है?", List.of("O₂", "CO₂", "H₂O", "O₃"), false);
        double at12 = new IdmlLayoutEstimator(12).height(q, IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, false, null);
        // 1 stem line (13.5 + 20.0 min leading) + 4 option lines (12.5 + 4 x 20.0 min leading)
        assertThat(at12).isCloseTo(13.5 + 20.0 + 12.5 + 80.0, org.assertj.core.data.Offset.offset(0.01));
        IdmlTemplateGenerator.Question longQ = new IdmlTemplateGenerator.Question("1",
                "Which of the following chemical compounds is formed when propene reacts with HBr in peroxide?",
                List.of("n-propyl alcohol", "n-propyl bromide", "Isopropyl bromide", "1,3-Dibromopropane"),
                null, null, false);
        double longAt16 = new IdmlLayoutEstimator(16).height(longQ, IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, false, null);
        double longAt10 = new IdmlLayoutEstimator(10).height(longQ, IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, false, null);
        assertThat(longAt10).isLessThan(longAt16);
    }

    @Test
    void balancedPlannerEliminatesStarvedFinalPageAndDistributesGapsUniformly() {
        // 14 equal 100 pt questions: greedy gives [6, 6, 2]; balanced DP gives [5, 5, 4] within +-1 question.
        List<Double> heights = Collections.nCopies(14, 100.0);
        IdmlPagePlanner.BalancedPlan balanced = IdmlPagePlanner.planBalanced(
                heights, null, 0.0, 12.0, false, List.of(), 20.0, true);

        assertThat(balanced.questionsPerPage()).containsExactly(5, 5, 4);
        assertThat(balanced.pageMetrics()).hasSize(3);
        for (IdmlPagePlanner.PageMetrics m : balanced.pageMetrics()) {
            assertThat(m.minimumLineSpacing()).isEqualTo(20.0);
            assertThat(m.overflow()).isZero();
            assertThat(m.utilizationPercent()).isGreaterThan(85.0);
        }
        // Pages with identical layout (page 1 and page 2, 5 Qs each) receive identical spacing.
        assertThat(balanced.pageMetrics().get(0).interQuestionSpacing())
                .isEqualTo(balanced.pageMetrics().get(1).interQuestionSpacing());
        assertThat(balanced.pageMetrics().get(0).questionToOptionSpacing())
                .isEqualTo(balanced.pageMetrics().get(1).questionToOptionSpacing());
        assertThat(balanced.pageMetrics().get(0).betweenOptionsSpacing())
                .isEqualTo(balanced.pageMetrics().get(1).betweenOptionsSpacing());
    }

    @Test
    void balancedPlannerKeepsPassageGroupsIntact() {
        List<Double> heights = List.of(150.0, 150.0, 150.0, 100.0, 100.0, 100.0);
        List<Integer> groups = Arrays.asList(null, null, null, 7, 7, 7);
        IdmlPagePlanner.BalancedPlan balanced = IdmlPagePlanner.planBalanced(
                heights, groups, 0.0, 12.0, false, List.of(), 20.0, true);

        assertThat(balanced.questionsPerPage()).containsExactly(3, 3);
    }

    @Test
    void balancedPlannerHandlesTwoColumnPagesWithoutMovingLeftColumnQuestions() {
        List<Double> heights = Collections.nCopies(12, 140.0);
        IdmlPagePlanner.BalancedPlan balanced = IdmlPagePlanner.planBalanced(
                heights, null, 0.0, 12.0, true, List.of(), 20.0, true);

        // Balanced DP evens 12 equal questions across 2 two-column pages: [6, 6].
        assertThat(balanced.questionsPerPage()).containsExactly(6, 6);
        assertThat(balanced.pageMetrics()).hasSize(2);
        assertThat(balanced.pageMetrics().get(0).overflow()).isZero();
        assertThat(balanced.pageMetrics().get(1).overflow()).isZero();
    }

    @Test
    void distributesUnusedSpaceAcrossOptionsStemAndInterQuestionGaps() {
        // 4 questions of 130 pt = 520 pt on a 671.81 pt page (651.81 pt capacity -> ~131.76 pt remaining).
        List<Double> heights = Collections.nCopies(4, 130.0);
        IdmlPagePlanner.SpacingOptions opts = new IdmlPagePlanner.SpacingOptions(
                Collections.nCopies(4, 3),
                Collections.nCopies(4, 13.0),
                0.0,
                true, true, true,
                Collections.nCopies(4, false),
                Collections.nCopies(4, false)
        );
        IdmlPagePlanner.BalancedPlan plan = IdmlPagePlanner.planBalanced(
                heights, null, 0.0, 12.0, false, List.of(4), 20.0, opts);

        double dBetween = plan.extraBetweenOptionsByQuestion().get(0);
        double dAfterQ = plan.extraAfterQuestionByQuestion().get(0);
        double dAfterOpt = plan.extraGapByQuestion().get(0);

        assertThat(dBetween).isGreaterThan(0.0).isLessThanOrEqualTo(IdmlPagePlanner.MAX_EXTRA_BETWEEN_OPTIONS);
        assertThat(dAfterQ).isGreaterThan(dBetween).isLessThanOrEqualTo(IdmlPagePlanner.MAX_EXTRA_AFTER_QUESTION);
        assertThat(dAfterOpt).isGreaterThan(dAfterQ).isLessThanOrEqualTo(IdmlPagePlanner.MAX_EXTRA_AFTER_OPTIONS);
        // Last question on the page expands between options & after stem, but gets 0 extra after options.
        assertThat(plan.extraBetweenOptionsByQuestion().get(3)).isEqualTo(dBetween);
        assertThat(plan.extraAfterQuestionByQuestion().get(3)).isEqualTo(dAfterQ);
        assertThat(plan.extraGapByQuestion().get(3)).isZero();

        IdmlPagePlanner.PageMetrics m = plan.pageMetrics().get(0);
        assertThat(m.overflow()).isZero();
        assertThat(m.utilizationPercent()).isGreaterThan(95.0);
    }

    @Test
    void fixedPatternExpandsUnderfilledPagesWithoutTouchingFullPages() {
        // Page 1: 4 questions totaling 671.80 pt (completely full against 671.81 pt capacity -> 0 extra).
        // Page 2: 3 questions totaling 480 pt (~191 pt below capacity -> expands all 3 gap types).
        List<Double> heights = List.of(167.95, 167.95, 167.95, 167.95, 160.0, 160.0, 160.0);
        IdmlPagePlanner.SpacingOptions opts = new IdmlPagePlanner.SpacingOptions(
                Collections.nCopies(7, 3),
                Collections.nCopies(7, 13.0),
                0.0,
                true, true, true,
                Collections.nCopies(7, false),
                Collections.nCopies(7, false)
        );
        IdmlPagePlanner.BalancedPlan plan = IdmlPagePlanner.planBalanced(
                heights, null, 0.0, 12.0, false, List.of(4, 3), 20.0, opts);

        assertThat(plan.questionsPerPage()).containsExactly(4, 3);
        for (int i = 0; i < 4; i++) {
            assertThat(plan.extraGapByQuestion().get(i)).isZero();
            assertThat(plan.extraAfterQuestionByQuestion().get(i)).isZero();
            assertThat(plan.extraBetweenOptionsByQuestion().get(i)).isZero();
        }
        assertThat(plan.extraBetweenOptionsByQuestion().get(4)).isGreaterThan(0.0);
        assertThat(plan.extraAfterQuestionByQuestion().get(4)).isGreaterThan(0.0);
        assertThat(plan.extraGapByQuestion().get(4)).isGreaterThan(0.0);
        assertThat(plan.pageMetrics().get(1).utilizationPercent()).isGreaterThan(96.0);
        assertThat(plan.pageMetrics().get(1).overflow()).isZero();
    }

    @Test
    void sparseThreeQuestionPageUtilizesCompleteTextAreaWithoutOverflow() {
        // 3 short questions totaling 420 pt (~231 pt below capacity): should expand evenly across options,
        // stem->options, and inter-question gaps to fill the text area (> 96% used, 0 overflow).
        List<Double> heights = Collections.nCopies(3, 140.0);
        IdmlPagePlanner.SpacingOptions opts = new IdmlPagePlanner.SpacingOptions(
                Collections.nCopies(3, 3),
                Collections.nCopies(3, 1.0),
                0.0,
                true, true, true,
                Collections.nCopies(3, false),
                Collections.nCopies(3, false)
        );
        IdmlPagePlanner.BalancedPlan plan = IdmlPagePlanner.planBalanced(
                heights, null, 0.0, 12.0, false, List.of(3), 20.0, opts);

        assertThat(plan.extraBetweenOptionsByQuestion().get(0)).isGreaterThan(6.0);
        assertThat(plan.extraAfterQuestionByQuestion().get(0)).isGreaterThan(12.0);
        assertThat(plan.extraGapByQuestion().get(0)).isGreaterThan(24.0);
        assertThat(plan.pageMetrics().get(0).utilizationPercent()).isGreaterThan(96.0);
        assertThat(plan.pageMetrics().get(0).overflow()).isZero();
    }

    @Test
    void respectsUserLockedDimensionsAndPerQuestionOverrides() {
        List<Double> heights = Collections.nCopies(4, 135.0);
        // Lock spaceAfterQuestion paper-wide, lock Q2's spaceAfterOptions.
        IdmlPagePlanner.SpacingOptions opts = new IdmlPagePlanner.SpacingOptions(
                Collections.nCopies(4, 3),
                Collections.nCopies(4, 15.0),
                1.0,
                false, true, true,
                Collections.nCopies(4, false),
                List.of(false, true, false, false)
        );
        IdmlPagePlanner.BalancedPlan plan = IdmlPagePlanner.planBalanced(
                heights, null, 0.0, 12.0, false, List.of(4), 20.0, opts);

        for (int i = 0; i < 4; i++) {
            assertThat(plan.extraAfterQuestionByQuestion().get(i)).isZero();
            assertThat(plan.extraBetweenOptionsByQuestion().get(i)).isGreaterThan(0.0);
        }
        assertThat(plan.extraGapByQuestion().get(1)).isZero();
        assertThat(plan.extraGapByQuestion().get(0)).isGreaterThan(0.0);
        assertThat(plan.extraGapByQuestion().get(2)).isGreaterThan(0.0);
    }

    @Test
    void rebalanceBySwappingResolvesOverflowingPagesUsingPagesWithSpace() {
        // Page 1 (4 Qs): 160, 160, 220, 175 -> 715 pt (overflows 671.81 pt capacity by >43 pt).
        // Page 2 (3 Qs): 140, 140, 180 -> 460 pt (plenty of spare space).
        List<Double> heights = List.of(160.0, 160.0, 220.0, 175.0, 140.0, 140.0, 180.0);
        List<Integer> swapGroup = Collections.nCopies(7, 0);
        List<IdmlPagePlanner.QuestionSwap> swaps = IdmlPagePlanner.rebalanceBySwapping(
                heights, List.of(4, 3), swapGroup, 0.0, false);

        assertThat(swaps).hasSize(1);
        assertThat(swaps.get(0)).isEqualTo(new IdmlPagePlanner.QuestionSwap(2, 4));
        // After swapping Q3 (220) <-> Q5 (140): Page 1 = 635 pt (<= 671.81), Page 2 = 540 pt (<= 671.81).
        List<Double> swapped = new java.util.ArrayList<>(heights);
        Collections.swap(swapped, 2, 4);
        IdmlPagePlanner.BalancedPlan after = IdmlPagePlanner.planBalanced(
                swapped, null, 0.0, 12.0, false, List.of(4, 3), 20.0, true);
        assertThat(after.pageMetrics().get(0).overflow()).isZero();
        assertThat(after.pageMetrics().get(1).overflow()).isZero();
    }

    @Test
    void rebalanceBySwappingNeverMovesLockedPassageOrDifferentSectionQuestions() {
        // Q3 (220 pt) is ungrouped on Page 1; Q5 (140 pt) is in a passage (null swapGroup), Q6 (145 pt) is ungrouped.
        List<Double> heights = List.of(160.0, 160.0, 220.0, 175.0, 140.0, 145.0, 180.0);
        List<Integer> swapGroup = Arrays.asList(0, 0, 0, 0, null, 0, 0);
        List<IdmlPagePlanner.QuestionSwap> swaps = IdmlPagePlanner.rebalanceBySwapping(
                heights, List.of(4, 3), swapGroup, 0.0, false);

        assertThat(swaps).hasSize(1);
        assertThat(swaps.get(0)).isEqualTo(new IdmlPagePlanner.QuestionSwap(2, 5));
    }

    @Test
    void capacityIncludesFullPageContentHeightWithoutSafetyMargin() {
        assertThat(IdmlPagePlanner.SAFETY_MARGIN).isZero();
        assertThat(IdmlPagePlanner.CAPACITY).isEqualTo(IdmlPagePlanner.PAGE_CONTENT_HEIGHT);

        // 4 questions totaling 660 pt now fit cleanly inside the 671.81 pt text area with 0 overflow.
        List<Double> heights = Collections.nCopies(4, 165.0);
        IdmlPagePlanner.BalancedPlan plan = IdmlPagePlanner.planBalanced(
                heights, null, 0.0, 12.0, false, List.of(4), 20.0, true);
        assertThat(plan.pageMetrics()).hasSize(1);
        assertThat(plan.pageMetrics().get(0).overflow()).isZero();
        assertThat(plan.pageMetrics().get(0).utilizationPercent()).isGreaterThan(99.0);
    }

    @Test
    void overflowingFixedPatternRedistributesQuestionsToPagesWithSpace() {
        // Fixed pattern [4, 3]: Page 1 overflows (4 x 180 = 720 > 671.81), Page 2 has space (3 x 140 = 420).
        List<Double> heights = List.of(180.0, 180.0, 180.0, 180.0, 140.0, 140.0, 140.0);
        IdmlPagePlanner.BalancedPlan plan = IdmlPagePlanner.planBalanced(
                heights, null, 0.0, 12.0, false, List.of(4, 3), 20.0, true);

        assertThat(plan.questionsPerPage()).containsExactly(3, 4);
        assertThat(plan.pageMetrics()).hasSize(2);
        assertThat(plan.pageMetrics().get(0).overflow()).isZero();
        assertThat(plan.pageMetrics().get(1).overflow()).isZero();
    }

    @Test
    void overflowingThreeQuestionPageRedistributesWhenNeighborHasSpace() {
        // Fixed pattern [3, 3]: Page 1 (3 Qs totaling 700 pt) overflows; Page 2 (420 pt) absorbs 1 question.
        List<Double> heights = List.of(240.0, 240.0, 220.0, 140.0, 140.0, 140.0);
        IdmlPagePlanner.BalancedPlan plan = IdmlPagePlanner.planBalanced(
                heights, null, 0.0, 12.0, false, List.of(3, 3), 20.0, true);

        assertThat(plan.questionsPerPage()).containsExactly(2, 4);
        assertThat(plan.pageMetrics()).hasSize(2);
        assertThat(plan.pageMetrics().get(0).overflow()).isZero();
        assertThat(plan.pageMetrics().get(1).overflow()).isZero();
    }

    @Test
    void tailPageAndSparseTwoQuestionPageFillFullTextAreaWithIncreasedOptionSpacing() {
        // Page 1 (2 Qs, 360 pt) and tail Page 2 (2 Qs, 320 pt = ~47.6% base): both expand dynamically to > 98% used.
        List<Double> heights = List.of(180.0, 180.0, 160.0, 160.0);
        IdmlPagePlanner.BalancedPlan plan = IdmlPagePlanner.planBalanced(
                heights, null, 0.0, 12.0, false, List.of(2, 2), 20.0, true);

        assertThat(plan.extraBetweenOptionsByQuestion().get(0)).isGreaterThan(18.0);
        assertThat(plan.extraBetweenOptionsByQuestion().get(2)).isGreaterThan(18.0);
        assertThat(plan.pageMetrics().get(0).utilizationPercent()).isGreaterThan(98.0);
        assertThat(plan.pageMetrics().get(1).utilizationPercent()).isGreaterThan(98.0);
        assertThat(plan.pageMetrics().get(0).overflow()).isZero();
        assertThat(plan.pageMetrics().get(1).overflow()).isZero();
    }

    @Test
    void twoColumnPairsMatchHeightsRowByRowWithEqualColumnCounts() {
        // 6 questions on page 1: equal split 3 left (Q1..Q3) and 3 right (Q4..Q6).
        // Even with differing base heights (Q4=140 vs Q1=160), Q4 matches Q1, Q5 matches Q2, Q6 matches Q3.
        List<Double> heights = List.of(160.0, 160.0, 160.0, 140.0, 150.0, 160.0);
        IdmlPagePlanner.BalancedPlan plan = IdmlPagePlanner.planBalanced(
                heights, null, 0.0, 12.0, true, List.of(6), 20.0, true);

        for (int r = 0; r < 3; r++) {
            double leftTotal = heights.get(r) + plan.extraAfterQuestionByQuestion().get(r)
                    + 3 * plan.extraBetweenOptionsByQuestion().get(r);
            double rightTotal = heights.get(3 + r) + plan.extraAfterQuestionByQuestion().get(3 + r)
                    + 3 * plan.extraBetweenOptionsByQuestion().get(3 + r);
            assertThat(rightTotal).isCloseTo(leftTotal, org.assertj.core.data.Offset.offset(0.3));
        }
        assertThat(plan.pageMetrics().get(0).overflow()).isZero();
        assertThat(plan.pageMetrics().get(0).utilizationPercent()).isGreaterThan(99.0);
    }

    @Test
    void twoColumnUnevenColumnsEachExpandIndependentlyToCoverCompletePageHeight() {
        // 7 questions on page 1: 4 left (Q1..Q4 at 145 pt each) and 3 right (Q5..Q7 at 145 pt each).
        // Unlike equal-count pages, the 3 right-column questions expand independently to cover the full 671.81 pt height.
        List<Double> heights = Collections.nCopies(7, 145.0);
        IdmlPagePlanner.BalancedPlan plan = IdmlPagePlanner.planBalanced(
                heights, null, 0.0, 12.0, true, List.of(7), 20.0, true);

        double rightSum = 0.0;
        for (int i = 4; i < 7; i++) {
            rightSum += heights.get(i) + plan.extraAfterQuestionByQuestion().get(i)
                    + 3 * plan.extraBetweenOptionsByQuestion().get(i)
                    + plan.extraGapByQuestion().get(i);
        }
        assertThat(rightSum).isCloseTo(IdmlPagePlanner.CAPACITY, org.assertj.core.data.Offset.offset(1.5));
        assertThat(plan.pageMetrics().get(0).overflow()).isZero();
        assertThat(plan.pageMetrics().get(0).utilizationPercent()).isGreaterThan(99.0);
    }

    @Test
    void twoColumnOddPagesBalanceCountsAcrossLeftAndRightInsteadOfFivePlusTwo() {
        // 7 short questions (119..139 pt): greedy would pack 5 on the left and leave only 2 on the right;
        // balanced split puts 4 on the left and 3 on the right, and both columns fill 671.81 pt evenly.
        List<Double> seven = List.of(119.0, 139.0, 139.0, 119.0, 119.0, 139.0, 119.0);
        assertThat(IdmlTemplateGenerator.leftColumnCountForPage(seven)).isEqualTo(4);

        IdmlPagePlanner.BalancedPlan sevenPlan = IdmlPagePlanner.planBalanced(
                seven, null, 0.0, 12.0, true, List.of(7), 20.0, true);
        double leftSum = 0.0;
        for (int i = 0; i < 4; i++) {
            leftSum += seven.get(i) + sevenPlan.extraAfterQuestionByQuestion().get(i)
                    + 3 * sevenPlan.extraBetweenOptionsByQuestion().get(i)
                    + sevenPlan.extraGapByQuestion().get(i);
        }
        double rightSum = 0.0;
        for (int i = 4; i < 7; i++) {
            rightSum += seven.get(i) + sevenPlan.extraAfterQuestionByQuestion().get(i)
                    + 3 * sevenPlan.extraBetweenOptionsByQuestion().get(i)
                    + sevenPlan.extraGapByQuestion().get(i);
        }
        assertThat(leftSum).isCloseTo(IdmlPagePlanner.CAPACITY, org.assertj.core.data.Offset.offset(1.5));
        assertThat(rightSum).isCloseTo(IdmlPagePlanner.CAPACITY, org.assertj.core.data.Offset.offset(1.5));
        assertThat(sevenPlan.pageMetrics().get(0).overflow()).isZero();

        // 5 short questions (125 pt each = 625 pt): splits 3 left + 2 right rather than packing all 5 left.
        List<Double> five = Collections.nCopies(5, 125.0);
        assertThat(IdmlTemplateGenerator.leftColumnCountForPage(five)).isEqualTo(3);
    }
}
