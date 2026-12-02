package com.qpaperqc.backend.application.jumbling;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies the chained-permutation algorithm against the exact worked example that defined it:
 * N=12, positions=[5,4,7,9,12], 4 copies, each copy derived from the previous one (never from the
 * master again). All 4 expected copies below are transcribed byte-for-byte from that example —
 * run here on a 13-page paper, since the last content page (13) never moves and stays last.
 */
class PageReorderAlgorithmTest {

    private static final List<Integer> POSITIONS = List.of(5, 4, 7, 9, 12);
    private static final int CONTENT_PAGES = 13;

    @Test
    void chainedFourCopies_matchWorkedExample() {
        List<List<Integer>> copies = PageReorderAlgorithm.generatePageOrders(POSITIONS, CONTENT_PAGES, 4);

        assertEquals(List.of(5, 4, 7, 9, 12, 1, 2, 3, 6, 8, 10, 11, 13), copies.get(0), "Copy 1");
        assertEquals(List.of(12, 9, 2, 6, 11, 5, 4, 7, 1, 3, 8, 10, 13), copies.get(1), "Copy 2");
        assertEquals(List.of(11, 6, 4, 1, 10, 12, 9, 2, 5, 7, 3, 8, 13), copies.get(2), "Copy 3");
        assertEquals(List.of(10, 1, 9, 5, 8, 11, 6, 4, 12, 2, 7, 3, 13), copies.get(3), "Copy 4");
    }

    @Test
    void everyCopy_isAPermutationOfAllContentPages() {
        List<List<Integer>> copies = PageReorderAlgorithm.generatePageOrders(POSITIONS, CONTENT_PAGES, 4);
        for (List<Integer> copy : copies) {
            assertEquals(CONTENT_PAGES, copy.size());
            assertEquals(CONTENT_PAGES, copy.stream().distinct().count(), "no page should repeat or be missing");
        }
    }

    @Test
    void singleCopy_equalsThePermutationItself() {
        List<List<Integer>> copies = PageReorderAlgorithm.generatePageOrders(POSITIONS, CONTENT_PAGES, 1);
        assertEquals(1, copies.size());
        assertEquals(List.of(5, 4, 7, 9, 12, 1, 2, 3, 6, 8, 10, 11, 13), copies.get(0));
    }

    @Test
    void positions_rejectsDuplicates() {
        assertThrows(IllegalArgumentException.class,
                () -> PageReorderAlgorithm.generatePageOrders(List.of(1, 1, 2), CONTENT_PAGES, 1));
    }

    @Test
    void positions_rejectsOutOfRange() {
        assertThrows(IllegalArgumentException.class,
                () -> PageReorderAlgorithm.generatePageOrders(List.of(14), CONTENT_PAGES, 1));
        assertThrows(IllegalArgumentException.class,
                () -> PageReorderAlgorithm.generatePageOrders(List.of(0), CONTENT_PAGES, 1));
    }

    /** The user's 30-question example: 8 content pages (page 8 holds Q29–30), rule 7,6,8,3,4. */
    @Test
    void lastContentPage_neverMovesAndCannotBeInTheRule() {
        IllegalArgumentException named = assertThrows(IllegalArgumentException.class,
                () -> PageReorderAlgorithm.generatePageOrders(List.of(7, 6, 8, 3, 4), 8, 1));
        assertEquals("Page 8 is the last content page — it always stays last and can't be part of the jumbling rule. "
                + "Use pages 1–7.", named.getMessage());

        List<List<Integer>> copies = PageReorderAlgorithm.generatePageOrders(List.of(7, 6, 3, 4), 8, 3);
        assertEquals(List.of(7, 6, 3, 4, 1, 2, 5, 8), copies.get(0));
        for (List<Integer> copy : copies) {
            assertEquals(8, copy.get(copy.size() - 1), "the last content page stays last in every copy");
        }
    }

    @Test
    void roughWorkPages_cannotBeInTheRule() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> PageReorderAlgorithm.generatePageOrders(List.of(2, 10), 8, 1));
        assertTrue(e.getMessage().startsWith("Page 10 is not a content page — this manuscript has 8 content pages"), e.getMessage());
    }

    /** A one-page paper has no pages to move, but its questions/options can still be jumbled. */
    @Test
    void aSingleContentPage_staysPutAndAcceptsOnlyPageOne() {
        assertEquals(List.of(List.of(1), List.of(1)), PageReorderAlgorithm.generatePageOrders(List.of(1), 1, 2));
        assertThrows(IllegalArgumentException.class, () -> PageReorderAlgorithm.generatePageOrders(List.of(2), 1, 1));
    }

    /** No fixed cap: a rule may name every movable page (spelling out the whole order), never more. */
    @Test
    void positions_mayNameEveryMovablePage() {
        List<List<Integer>> copies = PageReorderAlgorithm.generatePageOrders(List.of(7, 6, 5, 4, 3, 2, 1), 8, 1);
        assertEquals(List.of(7, 6, 5, 4, 3, 2, 1, 8), copies.get(0));
        assertThrows(IllegalArgumentException.class,
                () -> PageReorderAlgorithm.generateOrders(List.of("A", "B", "C", "D", "E"), List.of("A", "B", "C", "D"),
                        1, "option", "options"));
    }

    /** A last page full enough (Jumbling Master's fill %) is jumbled like any other. */
    @Test
    void aMovableLastPage_mayBeInTheRule() {
        List<List<Integer>> copies = PageReorderAlgorithm.generatePageOrders(List.of(7, 6, 8, 3, 4), 8, 1, true);
        assertEquals(List.of(7, 6, 8, 3, 4, 1, 2, 5), copies.get(0));
        assertThrows(IllegalArgumentException.class,
                () -> PageReorderAlgorithm.generatePageOrders(List.of(9), 8, 1, true));
    }

    @Test
    void positions_rejectsEmpty() {
        assertThrows(IllegalArgumentException.class,
                () -> PageReorderAlgorithm.generatePageOrders(List.of(), CONTENT_PAGES, 1));
    }

    @Test
    void copyCount_rejectsZeroAndBelow() {
        assertThrows(IllegalArgumentException.class,
                () -> PageReorderAlgorithm.generatePageOrders(POSITIONS, CONTENT_PAGES, 0));
    }

    @Test
    void copyCount_rejectsAboveMax() {
        assertThrows(IllegalArgumentException.class,
                () -> PageReorderAlgorithm.generatePageOrders(POSITIONS, CONTENT_PAGES, PageReorderAlgorithm.MAX_COPIES + 1));
    }

    /** The user's own worked example for the within-page reorder (Logic 2): T=[2,3] on a 4-question
     * page — perm=[2,3,1,4] — "2nd question becomes 1st, 3rd becomes 2nd, 1st becomes 3rd, 4th stays 4th". */
    @Test
    void applyPermutationToSlice_matchesWithinPageWorkedExample() {
        List<List<Integer>> orders = PageReorderAlgorithm.generatePositionOrders(
                List.of(2, 3), 4, 1, "question position", "question(s) on this page");
        assertEquals(List.of(2, 3, 1, 4), orders.get(0));

        List<String> slice = List.of("Q1", "Q2", "Q3", "Q4");
        List<String> reordered = PageReorderAlgorithm.applyPermutationToSlice(slice, orders.get(0));
        assertEquals(List.of("Q2", "Q3", "Q1", "Q4"), reordered);
    }

    /** A short last page (fewer real questions than questionsPerPage) uses the same full-length
     * permutation filtered down to values it actually has, in the same relative order — confirmed
     * behavior for the "drop out-of-range entries" decision. */
    @Test
    void applyPermutationToSlice_filtersOutOfRangePositionsForAShortPage() {
        List<Integer> fullPermutation = List.of(2, 3, 1, 4); // from a 4-question-per-page rule
        List<String> shortSlice = List.of("Q1", "Q2", "Q3"); // only 3 real questions on this page
        List<String> reordered = PageReorderAlgorithm.applyPermutationToSlice(shortSlice, fullPermutation);
        assertEquals(List.of("Q2", "Q3", "Q1"), reordered);
    }

    @Test
    void applyPermutationToSlice_isANoOpWhenPermutationIsIdentity() {
        List<String> slice = List.of("Q1", "Q2", "Q3");
        assertEquals(slice, PageReorderAlgorithm.applyPermutationToSlice(slice, List.of(1, 2, 3)));
    }

    @Test
    void generatePositionOrders_errorMessageReflectsTheGivenUnitLabel() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> PageReorderAlgorithm.generatePositionOrders(List.of(9), 4, 1, "question position", "question(s) on this page"));
        assertTrue(ex.getMessage().contains("Question position"), "message was: " + ex.getMessage());
        assertTrue(ex.getMessage().contains("question(s) on this page"), "message was: " + ex.getMessage());
    }

    // ==================== Logic 3: generic letter-based option reorder ====================

    private static final List<String> OPTION_LABELS = List.of("A", "B", "C", "D");

    /** The same chained algorithm, generalized to letters instead of numbers — must reduce to the
     * exact numeric result under the standard A=1,B=2,C=3,D=4 mapping (independently cross-checked
     * by hand against the equivalent 4-position numeric chain). */
    @Test
    void generateOrders_chainedLetterPermutation_matchesNumericEquivalent() {
        List<List<String>> letterCopies = PageReorderAlgorithm.generateOrders(
                List.of("B", "C"), OPTION_LABELS, 2, "option", "option(s) on this question");
        assertEquals(List.of("B", "C", "A", "D"), letterCopies.get(0), "Copy 1");
        assertEquals(List.of("C", "A", "B", "D"), letterCopies.get(1), "Copy 2");

        List<List<Integer>> numericCopies = PageReorderAlgorithm.generatePositionOrders(
                List.of(2, 3), 4, 2, "option", "option(s)");
        List<String> numericAsLetters0 = numericCopies.get(0).stream().map(n -> OPTION_LABELS.get(n - 1)).toList();
        List<String> numericAsLetters1 = numericCopies.get(1).stream().map(n -> OPTION_LABELS.get(n - 1)).toList();
        assertEquals(numericAsLetters0, letterCopies.get(0));
        assertEquals(numericAsLetters1, letterCopies.get(1));
    }

    @Test
    void generateOrders_rejectsALetterNotInTheUniverse() {
        assertThrows(IllegalArgumentException.class,
                () -> PageReorderAlgorithm.generateOrders(List.of("Z"), OPTION_LABELS, 1, "option", "option(s)"));
    }

    /** A question with fewer options than the widest one in the manuscript (e.g. only A-C, no D)
     * drops whatever letters it doesn't have from the shared chained order, in the same relative
     * order — same "drop out-of-range" rule as Logic 2's short last page, generalized to letters. */
    @Test
    void filterToPresent_dropsLettersNotInThisQuestionsOwnOptions() {
        List<String> fullOrder = List.of("B", "C", "A", "D");
        List<String> reordered = PageReorderAlgorithm.filterToPresent(fullOrder, List.of("A", "B", "C"));
        assertEquals(List.of("B", "C", "A"), reordered);
    }

    @Test
    void filterToPresent_isANoOpWhenEverythingIsPresent() {
        List<String> fullOrder = List.of("B", "C", "A", "D");
        assertEquals(fullOrder, PageReorderAlgorithm.filterToPresent(fullOrder, OPTION_LABELS));
    }
}
