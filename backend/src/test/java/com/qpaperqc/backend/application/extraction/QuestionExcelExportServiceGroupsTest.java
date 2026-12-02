package com.qpaperqc.backend.application.extraction;

import com.qpaperqc.backend.infrastructure.config.ExcelExportProperties;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuestionExcelExportServiceGroupsTest {

    // Equation rendering off — this test is only about row layout.
    private final QuestionExcelExportService service =
            new QuestionExcelExportService(new ExcelExportProperties(false, 140), null);

    private static QuestionRow q(String number, String ref) {
        return new QuestionRow(number, "HINDI", "प्रश्न " + number, List.of("क", "ख", "ग", "घ"), List.of(),
                null, 2, null, null, ref, null, null);
    }

    @Test
    void passageRowPrecedesItsFirstQuestionAndFigureRowFollowsIt() throws Exception {
        List<QuestionRow> rows = List.of(q("40", null), q("41", "G1"), q("42", "G1"), q("43", null),
                q("44", "G2"), q("45", "G2"));
        List<QuestionGroupRow> groups = List.of(
                new QuestionGroupRow("G1", "PASSAGE", "HINDI", "कविता पढ़कर प्रश्न 41-42 के उत्तर दीजिए", "पंक्ति एक\nपंक्ति दो", 2, null),
                new QuestionGroupRow("G2", "FIGURE", "HINDI", "चित्र देखकर उत्तर दीजिए", null, 3, null));

        byte[] bytes = service.export(rows, groups, "913Pages");

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Sheet sheet = workbook.getSheetAt(0);
            int groupCol = 3 + 4; // Q.No, Language, Question + 4 options
            assertEquals("Group", cell(sheet.getRow(0), groupCol));

            List<String> firstColumn = List.of(
                    cell(sheet.getRow(1), 0), cell(sheet.getRow(2), 0), cell(sheet.getRow(3), 0),
                    cell(sheet.getRow(4), 0), cell(sheet.getRow(5), 0), cell(sheet.getRow(6), 0),
                    cell(sheet.getRow(7), 0), cell(sheet.getRow(8), 0));
            assertEquals(List.of("40", "G1 Passage", "41", "42", "43", "44", "G2 Figure", "45"), firstColumn);

            String passageCell = cell(sheet.getRow(2), 2);
            assertTrue(passageCell.startsWith("कविता पढ़कर"), passageCell);
            assertTrue(passageCell.contains("पंक्ति एक\nपंक्ति दो"), "passage line breaks kept");
            assertEquals("G1", cell(sheet.getRow(3), groupCol));
            assertEquals("", cell(sheet.getRow(5), groupCol));
        }
    }

    private static QuestionRow single(String number, String language, String column, String ref) {
        return new QuestionRow(number, language, "text " + number, List.of("a", "b", "c", "d"), List.of(), null, 10, null, null,
                ref, "SINGLE", column);
    }

    @Test
    void passageGoesBeforeTheGroupsFirstQuestionInPaperOrderOnItsSide() throws Exception {
        // Page 10 of XXVI-1: Q40, Q41 in the left column; Q42–44 in the right column; G1 = Q41–44.
        // Side-by-side rows: (40 | 42), (41 | 43), (– | 44). The poem belongs before Q41 — row 2,
        // left — not before Q42, which the rows reach first (row 1, right).
        List<QuestionRow> rows = List.of(
                new QuestionRow("1", "ENGLISH", "q1", List.of("a"), List.of(), null, 3, null, null, null, "PAIRED", "RIGHT"),
                new QuestionRow("1", "HINDI", "प्र1", List.of("a"), List.of(), null, 3, null, null, null, "PAIRED", "LEFT"),
                single("40", "HINDI", "LEFT", null), single("41", "HINDI", "LEFT", "G1"),
                single("42", "HINDI", "RIGHT", "G1"), single("43", "HINDI", "RIGHT", "G1"), single("44", "HINDI", "RIGHT", "G1"));
        List<QuestionGroupRow> groups = List.of(new QuestionGroupRow("G1", "PASSAGE", "HINDI", "कविता", "पंक्ति", 10, null));

        byte[] bytes = service.export(rows, groups, "XXVI");

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            Sheet sheet = workbook.getSheetAt(0);
            int right = 3 + 4;
            List<String> layout = new java.util.ArrayList<>();
            for (int r = 1; r <= 5; r++) {
                layout.add(cell(sheet.getRow(r), 0) + " | " + cell(sheet.getRow(r), right));
            }
            assertEquals(List.of("01 | 01", "40 | 42", "G1 Passage | ", "41 | 43", " | 44"), layout);
        }
    }

    private static String cell(Row row, int col) {
        return row == null || row.getCell(col) == null ? "" : row.getCell(col).getStringCellValue();
    }
}
