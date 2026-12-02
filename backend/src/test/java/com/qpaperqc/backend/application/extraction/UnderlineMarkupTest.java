package com.qpaperqc.backend.application.extraction;

import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnderlineMarkupTest {

    /** The same clean-up GeminiExtractionClient applies to every extracted field. */
    private static String sanitize(String value) {
        String cleaned = LatexAutoDelimiter.stripSpuriousBlankMath(value);
        cleaned = LatexAutoDelimiter.convertBareScriptDigits(cleaned);
        return LatexAutoDelimiter.normalize(cleaned);
    }

    @Test
    void extractionCleanupLeavesUnderlineMarkupIntact() {
        assertEquals("The boy wants <u>something</u>. The underlined is a/an:",
                sanitize("The boy wants <u>something</u>. The underlined is a/an:"));
        assertEquals("'<u>Considering</u>, the price is not high.'", sanitize("'<u>Considering</u>, the price is not high.'"));
        assertEquals("नीचे <u>रेखांकित</u> शब्द", sanitize("नीचे <u>रेखांकित</u> शब्द"));
    }

    @Test
    void stripAndMentions() {
        assertEquals("The boy wants something.", UnderlineMarkup.strip("The boy wants <u>something</u>."));
        assertTrue(UnderlineMarkup.mentionsUnderlining("The underlined is a/an:"));
        assertTrue(UnderlineMarkup.mentionsUnderlining("रेखांकित शब्द का अर्थ"));
        assertFalse(UnderlineMarkup.mentionsUnderlining("The boy wants something."));
    }

    @Test
    void excelCellGetsRealUnderlineWithoutTheMarkers() throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            XSSFCell cell = workbook.createSheet().createRow(0).createCell(0);
            UnderlineMarkup.writeCell(cell, "The boy wants <u>something</u>.", workbook);

            assertEquals("The boy wants something.", cell.getStringCellValue());
            XSSFFont font = cell.getRichStringCellValue().getFontAtIndex("The boy wants ".length());
            assertEquals(XSSFFont.U_SINGLE, font.getUnderline());
        }
    }

    @Test
    void questionAboutAnUnderlinedWordWithNoUnderlineCapturedIsFlaggedForReview() {
        java.util.List<QuestionRow> rows = java.util.List.of(
                new QuestionRow("37", "ENGLISH", "The boy wants something. The underlined is a/an:", java.util.List.of("a"),
                        java.util.List.of(), null, 13, null, null, null, "SINGLE", "RIGHT"),
                new QuestionRow("33", "ENGLISH", "the underlined word: '<u>Considering</u>, the price'", java.util.List.of("a"),
                        java.util.List.of(), null, 13, null, null, null, "SINGLE", "LEFT"));

        java.util.List<String> notes = ExtractionConsistencyCheck.checkUnderlining(rows);

        assertEquals(java.util.List.of("Q37 (English) mentions an underlined word, but no underlining was captured"
                + " — check it against the page (page 13)."), notes);
    }

    @Test
    void barNotationAndIdenticalOptionsAreFlaggedForReview() {
        java.util.List<QuestionRow> rows = java.util.List.of(
                new QuestionRow("114", "ENGLISH", "Which one of the following is the largest?",
                        java.util.List.of("0.725", "$0.72\\overline{5}$", "$0.7\\overline{25}$", "$0.\\overline{725}$"),
                        java.util.List.of(), null, 38, null, null, null, "PAIRED", "RIGHT"),
                new QuestionRow("114", "HINDI", "निम्नलिखित में से कौन-सा एक सबसे बड़ा है ?",
                        java.util.List.of("0.725", "0.725", "0.725", "0.725"),
                        java.util.List.of(), null, 38, null, null, null, "PAIRED", "LEFT"),
                new QuestionRow("111", "ENGLISH", "If 20% of a number is 240 ...",
                        java.util.List.of("1440", "1400", "1450", "1460"),
                        java.util.List.of(), null, 38, null, null, null, "PAIRED", "RIGHT"));

        java.util.List<String> notes = ExtractionConsistencyCheck.checkNotation(rows);

        assertEquals(2, notes.size(), notes.toString());
        assertTrue(notes.get(0).startsWith("Q114 (English) uses bar notation"), notes.toString());
        assertTrue(notes.get(1).startsWith("Q114 (Hindi): all options came out identical"), notes.toString());
    }
}
