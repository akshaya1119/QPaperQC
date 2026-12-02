package com.qpaperqc.backend.application.idml;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IdmlTwoColumnPlannerTest {

    @Test
    void aShortQuestionGoesUnderALongOneInTheRightColumn() {
        // A040101T page 4 (12.5pt): Q20–Q22 down the left (522 of 628), Q23 (328) on the right — Q24 (162)
        // fits under it (490), so it belongs on this page, not the next.
        assertEquals(List.of(5), IdmlPagePlanner.planTwoColumns(List.of(180.0, 180.0, 162.0, 328.0, 162.0), null, 0));
    }

    @Test
    void aNewPageStartsOnlyWhenTheRightColumnIsFull() {
        // Left: 300+300; right: 300+300; the fifth starts page 2.
        assertEquals(List.of(4, 1), IdmlPagePlanner.planTwoColumns(List.of(300.0, 300.0, 300.0, 300.0, 300.0), null, 0));
    }

    @Test
    void aGroupStaysOnOnePageButMayContinueInTheRightColumn() {
        // Q1 (500) left; the group Q2–Q3 (100+400) runs into the right column — together on page 1.
        assertEquals(List.of(3), IdmlPagePlanner.planTwoColumns(List.of(500.0, 100.0, 400.0), Arrays.asList(null, 7, 7), 0));
        // Here the group (300+300+300) can't join page 1's leftovers, so it starts page 2 whole.
        assertEquals(List.of(2, 3), IdmlPagePlanner.planTwoColumns(List.of(600.0, 400.0, 300.0, 300.0, 300.0),
                Arrays.asList(null, null, 9, 9, 9), 0));
    }
}
