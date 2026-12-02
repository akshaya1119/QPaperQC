package com.qpaperqc.backend.application.jumbling;

import com.qpaperqc.backend.web.dto.JumblingExportRequest;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

/**
 * Question/Options Mapping export — Excel (Apache POI) and PDF (PDFBox), matching this app's
 * existing export conventions ({@code QuestionExcelExportService}, {@code
 * ErrorReportExportService}). Content is copy numbers, question numbers, and option letters only
 * (no manuscript text), so no bilingual/embedded-font handling is needed — the PDFBox standard
 * Helvetica fonts cover it.
 */
@Service
public class JumblingExportService {

    private static final List<String> COLUMN_LABELS = List.of(
            "Copy Number", "Page Number in Copy", "Position in Copy", "Option Number in Copy",
            "Page Number in Master", "Question Number in Master", "Option In Master");

    // Relative weights, scaled to fit the PDF page width; used as literal starting widths for Excel.
    private static final List<Float> COLUMN_WEIGHTS = List.of(65f, 90f, 85f, 110f, 100f, 130f, 90f);

    public byte[] exportExcel(JumblingExportRequest request) {
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("Question Options Mapping");

            CellStyle headerStyle = headerStyle(workbook);
            CellStyle bodyStyle = bodyStyle(workbook);

            Row header = sheet.createRow(0);
            for (int i = 0; i < COLUMN_LABELS.size(); i++) {
                writeCell(header, i, COLUMN_LABELS.get(i), headerStyle);
            }

            int rowIndex = 1;
            for (JumblingExportRequest.Row row : request.rows()) {
                Row sheetRow = sheet.createRow(rowIndex++);
                writeCell(sheetRow, 0, String.valueOf(row.copyNumber()), bodyStyle);
                writeCell(sheetRow, 1, row.pageNumberInCopy(), bodyStyle);
                writeCell(sheetRow, 2, row.positionInCopy(), bodyStyle);
                writeCell(sheetRow, 3, row.optionNumberInCopy(), bodyStyle);
                writeCell(sheetRow, 4, row.pageNumberInMaster(), bodyStyle);
                writeCell(sheetRow, 5, row.questionNumberInMaster(), bodyStyle);
                writeCell(sheetRow, 6, row.optionInMaster(), bodyStyle);
            }

            for (int i = 0; i < COLUMN_LABELS.size(); i++) {
                sheet.setColumnWidth(i, (int) Math.round(COLUMN_WEIGHTS.get(i) / 6.0 * 256));
            }
            sheet.createFreezePane(0, 1);
            int lastRow = rowIndex - 1;
            if (lastRow >= 1) {
                sheet.setAutoFilter(new CellRangeAddress(0, lastRow, 0, COLUMN_LABELS.size() - 1));
            }

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to generate Excel export", e);
        }
    }

    public byte[] exportPdf(JumblingExportRequest request) {
        float bodyFontSize = 9f;
        float headerFontSize = 10f;
        float titleFontSize = 13f;
        float margin = 40f;
        float lineHeight = bodyFontSize + 6f;
        float cellPadding = 4f;

        PDRectangle pageSize = PDRectangle.A4;
        float usableWidth = pageSize.getWidth() - 2 * margin;
        float totalWeight = (float) COLUMN_WEIGHTS.stream().mapToDouble(Float::doubleValue).sum();
        float scale = usableWidth / totalWeight;
        List<Float> columnWidths = COLUMN_WEIGHTS.stream().map(w -> w * scale).toList();
        float tableWidth = (float) columnWidths.stream().mapToDouble(Float::doubleValue).sum();

        try (PDDocument document = new PDDocument()) {
            PDFont regularFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDFont boldFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

            PdfGridState state = new PdfGridState(document, pageSize, margin, columnWidths, tableWidth);
            state.startPage();
            drawText(state, "Question Options Mapping — " + request.manuscriptName(), state.margin, state.y, titleFontSize, boldFont);
            state.y -= titleFontSize + 14f;
            state.tableTopY = state.y;
            drawRow(state, COLUMN_LABELS, headerFontSize, lineHeight, cellPadding, boldFont, true);

            for (JumblingExportRequest.Row row : request.rows()) {
                if (state.y - lineHeight - 2 * cellPadding < margin) {
                    state.finishGrid();
                    state.endPage();
                    state.startPage();
                    state.y -= titleFontSize; // keep table start consistent on continuation pages
                    state.tableTopY = state.y;
                    drawRow(state, COLUMN_LABELS, headerFontSize, lineHeight, cellPadding, boldFont, true);
                }
                List<String> cells = List.of(String.valueOf(row.copyNumber()), orEmpty(row.pageNumberInCopy()),
                        orEmpty(row.positionInCopy()), orEmpty(row.optionNumberInCopy()), orEmpty(row.pageNumberInMaster()),
                        orEmpty(row.questionNumberInMaster()), orEmpty(row.optionInMaster()));
                drawRow(state, cells, bodyFontSize, lineHeight, cellPadding, regularFont, false);
            }
            state.finishGrid();
            state.endPage();

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to generate PDF export", e);
        }
    }

    private void drawRow(PdfGridState state, List<String> cells, float fontSize, float lineHeight, float padding,
                          PDFont font, boolean isHeader) throws IOException {
        float rowHeight = lineHeight + 2 * padding;
        float x = state.margin;
        for (int i = 0; i < cells.size(); i++) {
            drawText(state, cells.get(i), x + padding, state.y - fontSize - padding + 2, fontSize, font);
            x += state.columnWidths.get(i);
        }
        state.y -= rowHeight;
        // Horizontal boundary under this row — every row, including the header, per the explicit
        // "make cell boundaries visible" request (not just a rule under the header).
        state.stream.moveTo(state.margin, state.y);
        state.stream.lineTo(state.margin + state.tableWidth, state.y);
        state.stream.stroke();
        if (isHeader) {
            state.stream.moveTo(state.margin, state.tableTopY);
            state.stream.lineTo(state.margin + state.tableWidth, state.tableTopY);
            state.stream.stroke();
        }
    }

    private void drawText(PdfGridState state, String text, float x, float y, float fontSize, PDFont font) throws IOException {
        state.stream.beginText();
        state.stream.setFont(font, fontSize);
        state.stream.newLineAtOffset(x, y);
        state.stream.showText(text == null ? "" : text);
        state.stream.endText();
    }

    private String orEmpty(String value) {
        return value == null ? "" : value;
    }

    private CellStyle headerStyle(Workbook workbook) {
        CellStyle style = workbook.createCellStyle();
        Font font = workbook.createFont();
        font.setBold(true);
        font.setColor(IndexedColors.WHITE.getIndex());
        style.setFont(font);
        style.setFillForegroundColor(IndexedColors.DARK_BLUE.getIndex());
        style.setFillPattern(org.apache.poi.ss.usermodel.FillPatternType.SOLID_FOREGROUND);
        style.setAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        applyThinBorders(style);
        return style;
    }

    private CellStyle bodyStyle(Workbook workbook) {
        CellStyle style = workbook.createCellStyle();
        style.setAlignment(HorizontalAlignment.CENTER);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        applyThinBorders(style);
        return style;
    }

    private void applyThinBorders(CellStyle style) {
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);
    }

    private void writeCell(Row row, int col, String value, CellStyle style) {
        Cell cell = row.createCell(col);
        cell.setCellValue(value == null ? "" : value);
        cell.setCellStyle(style);
    }

    /** Mutable holder for the in-progress PDF page/content-stream and the running set of column
     * vertical-boundary lines, which are drawn once per page (spanning the whole table height on
     * that page) rather than per row, so the grid reads as continuous cell boundaries. */
    private static final class PdfGridState {
        private final PDDocument document;
        private final PDRectangle pageSize;
        private final float margin;
        private final List<Float> columnWidths;
        private final float tableWidth;
        private PDPageContentStream stream;
        private float y;
        private float tableTopY;

        PdfGridState(PDDocument document, PDRectangle pageSize, float margin, List<Float> columnWidths, float tableWidth) {
            this.document = document;
            this.pageSize = pageSize;
            this.margin = margin;
            this.columnWidths = columnWidths;
            this.tableWidth = tableWidth;
        }

        void startPage() throws IOException {
            PDPage page = new PDPage(pageSize);
            document.addPage(page);
            stream = new PDPageContentStream(document, page);
            y = pageSize.getHeight() - margin;
        }

        /** Draws the vertical column-boundary lines spanning from the table's top on this page down
         * to the last row drawn — called right before the page (or the whole document) ends. */
        void finishGrid() throws IOException {
            float x = margin;
            for (float width : columnWidths) {
                stream.moveTo(x, tableTopY);
                stream.lineTo(x, y);
                stream.stroke();
                x += width;
            }
            stream.moveTo(x, tableTopY);
            stream.lineTo(x, y);
            stream.stroke();
        }

        void endPage() throws IOException {
            stream.close();
        }
    }
}
