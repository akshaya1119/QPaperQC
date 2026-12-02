package com.qpaperqc.backend.application.jumbling;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class JumblingPageNumbersTest {

    /** 3 master content pages: page1 has 2 questions, page2 has 3, page3 has 2 (7 questions total).
     * A copy's pageOrder = [2,1,3] (master page 2 first, then 1, then 3). Regardless of whether the
     * questions inside each block were reordered (Logic 2) or not (Logic 1), block sizes are
     * unchanged, so the derived page numbers must line up with this hand-computed flattening:
     * position 1-3 -> master page 2 / copy page 1, position 4-5 -> master page 1 / copy page 2,
     * position 6-7 -> master page 3 / copy page 3. */
    @Test
    void derive_walksBlocksBySizeRegardlessOfWithinBlockOrder() {
        List<List<String>> questionSlices = List.of(
                List.of("Q1", "Q2"),             // master page 1 (index 0), 2 questions
                List.of("Q3", "Q4", "Q5"),        // master page 2 (index 1), 3 questions
                List.of("Q6", "Q7"));             // master page 3 (index 2), 2 questions

        List<Integer> pageOrder = List.of(2, 1, 3);

        List<JumblingPageNumbers.PageNumbers> result = JumblingPageNumbers.derive(pageOrder, questionSlices);

        assertEquals(7, result.size());
        // Block 1: master page 2 (3 questions) -> copy page 1
        assertEquals(new JumblingPageNumbers.PageNumbers(2, 1), result.get(0));
        assertEquals(new JumblingPageNumbers.PageNumbers(2, 1), result.get(1));
        assertEquals(new JumblingPageNumbers.PageNumbers(2, 1), result.get(2));
        // Block 2: master page 1 (2 questions) -> copy page 2
        assertEquals(new JumblingPageNumbers.PageNumbers(1, 2), result.get(3));
        assertEquals(new JumblingPageNumbers.PageNumbers(1, 2), result.get(4));
        // Block 3: master page 3 (2 questions) -> copy page 3
        assertEquals(new JumblingPageNumbers.PageNumbers(3, 3), result.get(5));
        assertEquals(new JumblingPageNumbers.PageNumbers(3, 3), result.get(6));
    }

    @Test
    void derive_identityPageOrderMatchesMasterPageNumbersDirectly() {
        List<List<String>> questionSlices = List.of(List.of("Q1", "Q2"), List.of("Q3", "Q4"));
        List<JumblingPageNumbers.PageNumbers> result = JumblingPageNumbers.derive(List.of(1, 2), questionSlices);
        assertEquals(new JumblingPageNumbers.PageNumbers(1, 1), result.get(0));
        assertEquals(new JumblingPageNumbers.PageNumbers(2, 2), result.get(2));
    }
}
