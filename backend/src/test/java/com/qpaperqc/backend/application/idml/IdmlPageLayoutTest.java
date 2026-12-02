package com.qpaperqc.backend.application.idml;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdmlPageLayoutTest {

    @Test
    void evenlyDivisible_noRoughWork() {
        IdmlPageLayout.Layout layout = IdmlPageLayout.compute(12, 4, 3);
        assertEquals(3, layout.contentPages());
        assertEquals(0, layout.roughWorkPages());
    }

    @Test
    void notEvenlyDivisible_roundsUpContentPages() {
        IdmlPageLayout.Layout layout = IdmlPageLayout.compute(10, 4, 5);
        assertEquals(3, layout.contentPages()); // ceil(10/4) = 3
        assertEquals(2, layout.roughWorkPages());
    }

    @Test
    void expectedPagesSmallerThanContent_roughWorkFloorsAtZero() {
        IdmlPageLayout.Layout layout = IdmlPageLayout.compute(12, 4, 1);
        assertEquals(3, layout.contentPages());
        assertEquals(0, layout.roughWorkPages());
    }

    @Test
    void coverCounts_matchWhenTheyAccountForTheFullTotal() {
        // 12 questions / 4 per page = 3 content pages, expectedPages=5 -> 2 rough-work pages.
        IdmlPageLayout.Layout layout = IdmlPageLayout.compute(12, 4, 5);
        // 1 front cover + 3 content + 2 rough work + 1 back cover = 7.
        assertTrue(IdmlPageLayout.coverCountsAccountForTotal(layout, 1, 1, 7));
    }

    @Test
    void coverCounts_mismatchIsDetected() {
        IdmlPageLayout.Layout layout = IdmlPageLayout.compute(12, 4, 5);
        assertFalse(IdmlPageLayout.coverCountsAccountForTotal(layout, 1, 1, 8), "wrong total must not pass");
        assertFalse(IdmlPageLayout.coverCountsAccountForTotal(layout, 0, 0, 7), "missing cover counts must not pass");
    }

    @Test
    void hundredQuestionsFourPerPageInA32PageBudget() {
        // File 3126 (Bilingual, 100 questions): 25 content pages + 7 rough work = the 32 pages exported.
        IdmlPageLayout.Layout layout = IdmlPageLayout.compute(100, 4, 32);
        assertEquals(25, layout.contentPages());
        assertEquals(7, layout.roughWorkPages());
        assertTrue(IdmlPageLayout.coverCountsAccountForTotal(layout, 0, 0, 32));
    }
}
