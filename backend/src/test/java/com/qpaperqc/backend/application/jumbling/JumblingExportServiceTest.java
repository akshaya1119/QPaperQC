package com.qpaperqc.backend.application.jumbling;

import com.qpaperqc.backend.web.dto.JumblingExportRequest;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JumblingExportServiceTest {

    private final JumblingExportService service = new JumblingExportService();

    private static JumblingExportRequest sampleRequest() {
        List<JumblingExportRequest.Row> rows = List.of(
                new JumblingExportRequest.Row(1, "01", "01", "", "03", "05", ""),
                new JumblingExportRequest.Row(1, "01", "01", "A", "03", "05", "A"),
                new JumblingExportRequest.Row(1, "01", "01", "B", "03", "05", "B"),
                new JumblingExportRequest.Row(1, "01", "01", "C", "03", "05", "C"),
                new JumblingExportRequest.Row(1, "01", "01", "D", "03", "05", "D"));
        return new JumblingExportRequest("Test Manuscript.pdf", rows);
    }

    @Test
    void excel_isAWellFormedWorkbookWithHeaderAndDataRows() throws IOException {
        byte[] bytes = service.exportExcel(sampleRequest());
        assertTrue(bytes.length > 0);

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
            var sheet = workbook.getSheetAt(0);
            assertEquals("Copy Number", sheet.getRow(0).getCell(0).getStringCellValue());
            assertEquals("Option In Master", sheet.getRow(0).getCell(6).getStringCellValue());

            assertEquals("1", sheet.getRow(1).getCell(0).getStringCellValue());
            assertEquals("01", sheet.getRow(1).getCell(1).getStringCellValue()); // page in copy
            assertEquals("01", sheet.getRow(1).getCell(2).getStringCellValue()); // position in copy
            assertEquals("", sheet.getRow(1).getCell(3).getStringCellValue());   // option in copy (question row)
            assertEquals("03", sheet.getRow(1).getCell(4).getStringCellValue()); // page in master
            assertEquals("05", sheet.getRow(1).getCell(5).getStringCellValue()); // question in master

            assertEquals("A", sheet.getRow(2).getCell(3).getStringCellValue());
            assertEquals("D", sheet.getRow(5).getCell(3).getStringCellValue());
        }
    }

    @Test
    void pdf_isAWellFormedDocumentContainingTheExpectedText() throws IOException {
        byte[] bytes = service.exportPdf(sampleRequest());
        assertTrue(bytes.length > 0);
        assertEquals('%', (char) bytes[0]);
        assertEquals('P', (char) bytes[1]);
        assertEquals('D', (char) bytes[2]);
        assertEquals('F', (char) bytes[3]);

        try (PDDocument document = Loader.loadPDF(bytes)) {
            assertEquals(1, document.getNumberOfPages());
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("Question Options Mapping"));
            assertTrue(text.contains("Test Manuscript.pdf"));
            assertTrue(text.contains("Copy Number"));
            assertTrue(text.contains("05"));
        }
    }

    @Test
    void pdf_paginatesWhenRowsExceedOnePage() throws IOException {
        List<JumblingExportRequest.Row> manyRows = new java.util.ArrayList<>();
        for (int i = 1; i <= 200; i++) {
            String n = String.format("%03d", i);
            manyRows.add(new JumblingExportRequest.Row(1, "01", n, "", "01", n, ""));
        }
        byte[] bytes = service.exportPdf(new JumblingExportRequest("Big Manuscript.pdf", manyRows));

        try (PDDocument document = Loader.loadPDF(bytes)) {
            assertTrue(document.getNumberOfPages() > 1, "200 rows should overflow a single A4 page");
        }
    }
}
