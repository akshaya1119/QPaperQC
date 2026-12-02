package com.qpaperqc.backend.application;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PageCountPagePatternTest {

    @Test
    void listedPagesAreKeptAsTheyAre() {
        assertEquals("4,4,3", PageCountMasterService.normalizePagePattern(" 4, 4 ,3 ", 11, 24));
    }

    @Test
    void repeatsAreWrittenOut() {
        // A 75-question bilingual paper: 15 pages of 4, then 5 pages of 3.
        String pattern = PageCountMasterService.normalizePagePattern("15x4, 5x3", 75, 24);
        assertEquals(20, pattern.split(",").length);
        assertTrue(pattern.startsWith("4,4,4") && pattern.endsWith("3,3,3,3,3"), pattern);
        assertEquals(pattern, PageCountMasterService.normalizePagePattern("15×4,5X3", 75, 24));
    }

    @Test
    void blankMeansNone() {
        assertNull(PageCountMasterService.normalizePagePattern("  ", 75, 24));
        assertNull(PageCountMasterService.normalizePagePattern(null, 75, 24));
    }

    @Test
    void mistakesAreRefusedWithAClearMessage() {
        var sum = assertThrows(IllegalArgumentException.class, () -> PageCountMasterService.normalizePagePattern("4,4,4", 75, 24));
        assertTrue(sum.getMessage().contains("add up to 12") && sum.getMessage().contains("75"), sum.getMessage());
        var pages = assertThrows(IllegalArgumentException.class, () -> PageCountMasterService.normalizePagePattern("25x3", 75, 24));
        assertTrue(pages.getMessage().contains("25 pages") && pages.getMessage().contains("24"), pages.getMessage());
        var zero = assertThrows(IllegalArgumentException.class, () -> PageCountMasterService.normalizePagePattern("0,4,4", 8, 24));
        assertTrue(zero.getMessage().contains("at least 1"), zero.getMessage());
        var word = assertThrows(IllegalArgumentException.class, () -> PageCountMasterService.normalizePagePattern("4,four", 8, 24));
        assertTrue(word.getMessage().contains("not a number"), word.getMessage());
    }
}
