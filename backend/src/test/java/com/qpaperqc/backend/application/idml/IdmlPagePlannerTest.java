package com.qpaperqc.backend.application.idml;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IdmlPagePlannerTest {

    @Test
    void shortQuestionsFillAPageBeyondTheOldFixedCount() {
        // 100 pt each: six fit in the 628 pt usable height, where the Page Count Master said 4.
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
        assertThat(IdmlPagePlanner.plan(heights, null, 10)).containsExactly(5, 2); // 5×100 + 4×10 = 540; a 6th makes 650
    }

    @Test
    void theEstimateMatchesTheMeasuredFormulaAndShrinksWithTheFont() {
        IdmlTemplateGenerator.Question q = new IdmlTemplateGenerator.Question("1", "What is the chemical formula of ozone?",
                List.of("O₂", "CO₂", "H₂O", "O₃"), "ओज़ोन का रासायनिक सूत्र क्या है?", List.of("O₂", "CO₂", "H₂O", "O₃"), false);
        double at12 = new IdmlLayoutEstimator(12).height(q, IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, false, null);
        // one line of question text (20.2 + 17.27) + four option lines (20.6 + 4 × 16)
        assertThat(at12).isCloseTo(20.2 + 17.27 + 20.6 + 64, org.assertj.core.data.Offset.offset(0.01));
        double at10 = new IdmlLayoutEstimator(10).height(q, IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, false, null);
        assertThat(at10).isLessThan(at12);
    }
}
