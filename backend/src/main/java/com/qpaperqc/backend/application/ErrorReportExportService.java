package com.qpaperqc.backend.application;

import com.qpaperqc.backend.application.extraction.UnderlineMarkup;
import com.qpaperqc.backend.application.pdf.ScriptAwarePdfText;
import com.qpaperqc.backend.web.dto.ErrorReportExportRequest;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Reports → "Error Report" export — one Excel or PDF file per manuscript, built from exactly the
 * rows/columns the screen currently shows (the rule filter and column-visibility toggle are both
 * client-side, so the frontend hands over the already-filtered, already-column-picked data rather
 * than the backend re-deriving the same view a second time).
 *
 * <p>The PDF renderer is script-aware — see {@link ScriptAwarePdfText}.
 */
@Service
public class ErrorReportExportService {

    private static final List<String> COLUMN_ORDER = List.of(
            "level", "questionNumber", "language", "ruleName", "category", "severity", "description", "originalText", "suggestedCorrection", "status");

    private static final Map<String, String> COLUMN_LABELS = Map.ofEntries(
            Map.entry("level", "Level"),
            Map.entry("questionNumber", "Q#"),
            Map.entry("language", "Language"),
            Map.entry("ruleName", "Rule"),
            Map.entry("category", "Category"),
            Map.entry("severity", "Severity"),
            Map.entry("description", "Description"),
            Map.entry("originalText", "Original Text"),
            Map.entry("suggestedCorrection", "Suggested Correction"),
            Map.entry("status", "Status"));

    // Relative widths (points, at 1.0 scale) — scaled down together to fit the PDF page width,
    // used as-is (via autoSizeColumn) for Excel.
    private static final Map<String, Float> COLUMN_WEIGHTS = Map.ofEntries(
            Map.entry("level", 55f),
            Map.entry("questionNumber", 35f),
            Map.entry("language", 65f),
            Map.entry("ruleName", 130f),
            Map.entry("category", 90f),
            Map.entry("severity", 55f),
            Map.entry("description", 230f),
            Map.entry("originalText", 150f),
            Map.entry("suggestedCorrection", 150f),
            Map.entry("status", 55f));

    public byte[] exportExcel(ErrorReportExportRequest request) {
        List<String> columns = resolveColumns(request.columns());
        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            Sheet sheet = workbook.createSheet("Errors");

            Font headerFont = workbook.createFont();
            headerFont.setBold(true);
            CellStyle headerStyle = workbook.createCellStyle();
            headerStyle.setFont(headerFont);

            Row headerRow = sheet.createRow(0);
            for (int i = 0; i < columns.size(); i++) {
                Cell cell = headerRow.createCell(i);
                cell.setCellValue(COLUMN_LABELS.get(columns.get(i)));
                cell.setCellStyle(headerStyle);
            }

            int rowIndex = 1;
            for (ErrorReportExportRequest.Row row : request.rows()) {
                Row xlsxRow = sheet.createRow(rowIndex++);
                for (int i = 0; i < columns.size(); i++) {
                    UnderlineMarkup.writeCell(xlsxRow.createCell(i), valueFor(row, columns.get(i)), workbook);
                }
            }

            for (int i = 0; i < columns.size(); i++) {
                sheet.autoSizeColumn(i);
            }

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public byte[] exportPdf(ErrorReportExportRequest request) {
        List<String> columns = resolveColumns(request.columns());
        float bodyFontSize = 8f;
        float headerFontSize = 9f;
        float titleFontSize = 13f;
        float margin = 30f;
        float lineHeight = bodyFontSize + 4f;
        float cellPadding = 3f;

        PDRectangle pageSize = new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth()); // landscape
        float usableWidth = pageSize.getWidth() - 2 * margin;

        float totalWeight = columns.stream().map(COLUMN_WEIGHTS::get).reduce(0f, Float::sum);
        float scale = usableWidth / totalWeight;
        List<Float> columnWidths = columns.stream().map(c -> COLUMN_WEIGHTS.get(c) * scale).toList();

        try (PDDocument document = new PDDocument()) {
            ScriptAwarePdfText.Fonts fonts = ScriptAwarePdfText.Fonts.load(document);
            PdfPageState state = new PdfPageState(document, pageSize, margin);
            state.startPage();
            ScriptAwarePdfText.drawLine(state.stream, fonts, "Error Report — " + request.manuscriptName(), state.margin, state.y, titleFontSize);
            state.y -= titleFontSize + 12f;
            drawHeaderRow(state, columns, columnWidths, headerFontSize, lineHeight, cellPadding, fonts);

            for (ErrorReportExportRequest.Row row : request.rows()) {
                List<List<String>> wrappedCells = new ArrayList<>();
                int maxLines = 1;
                for (int i = 0; i < columns.size(); i++) {
                    List<String> lines = ScriptAwarePdfText.wrapText(
                            fonts, UnderlineMarkup.strip(valueFor(row, columns.get(i))), bodyFontSize,
                            columnWidths.get(i) - 2 * cellPadding);
                    wrappedCells.add(lines);
                    maxLines = Math.max(maxLines, lines.size());
                }
                float rowHeight = maxLines * lineHeight + 2 * cellPadding;

                if (state.y - rowHeight < margin) {
                    state.endPage();
                    state.startPage();
                    drawHeaderRow(state, columns, columnWidths, headerFontSize, lineHeight, cellPadding, fonts);
                }
                drawDataRow(state, wrappedCells, columnWidths, bodyFontSize, lineHeight, cellPadding, rowHeight, fonts);
            }
            state.endPage();

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void drawHeaderRow(PdfPageState state, List<String> columns, List<Float> widths, float fontSize,
                                float lineHeight, float padding, ScriptAwarePdfText.Fonts fonts) throws IOException {
        float rowHeight = lineHeight + 2 * padding;
        float x = state.margin;
        for (int i = 0; i < columns.size(); i++) {
            ScriptAwarePdfText.drawLine(state.stream, fonts, COLUMN_LABELS.get(columns.get(i)), x + padding, state.y - fontSize - padding + 2, fontSize);
            x += widths.get(i);
        }
        state.y -= rowHeight;
        state.stream.moveTo(state.margin, state.y);
        state.stream.lineTo(state.margin + widths.stream().reduce(0f, Float::sum), state.y);
        state.stream.stroke();
    }

    private void drawDataRow(PdfPageState state, List<List<String>> wrappedCells, List<Float> widths, float fontSize,
                              float lineHeight, float padding, float rowHeight, ScriptAwarePdfText.Fonts fonts) throws IOException {
        float x = state.margin;
        float topY = state.y;
        for (int i = 0; i < wrappedCells.size(); i++) {
            float textY = topY - fontSize - padding + 2;
            for (String line : wrappedCells.get(i)) {
                ScriptAwarePdfText.drawLine(state.stream, fonts, line, x + padding, textY, fontSize);
                textY -= lineHeight;
            }
            x += widths.get(i);
        }
        state.y = topY - rowHeight;
        state.stream.moveTo(state.margin, state.y);
        state.stream.lineTo(state.margin + widths.stream().reduce(0f, Float::sum), state.y);
        state.stream.stroke();
    }

    private List<String> resolveColumns(List<String> requested) {
        if (requested == null || requested.isEmpty()) {
            return COLUMN_ORDER;
        }
        return COLUMN_ORDER.stream().filter(requested::contains).toList();
    }

    private String valueFor(ErrorReportExportRequest.Row row, String column) {
        return switch (column) {
            case "level" -> row.level() == null ? "" : ("DOCUMENT".equals(row.level()) ? "Document" : "Question");
            case "questionNumber" -> orEmpty(row.questionNumber());
            case "language" -> orEmpty(row.language());
            case "ruleName" -> orEmpty(row.ruleName());
            case "category" -> orEmpty(row.category());
            case "severity" -> orEmpty(row.severity());
            case "description" -> orEmpty(row.description());
            case "originalText" -> orEmpty(row.originalText());
            case "suggestedCorrection" -> orEmpty(row.suggestedCorrection());
            case "status" -> orEmpty(row.status());
            default -> "";
        };
    }

    private String orEmpty(String value) {
        return value == null ? "" : value;
    }

    /** Small mutable holder for the in-progress PDF page/content-stream — PDFBox content streams
     * must be explicitly opened per page and closed before the next one starts. */
    private static final class PdfPageState {
        private final PDDocument document;
        private final PDRectangle pageSize;
        private final float margin;
        private PDPageContentStream stream;
        private float y;

        PdfPageState(PDDocument document, PDRectangle pageSize, float margin) {
            this.document = document;
            this.pageSize = pageSize;
            this.margin = margin;
        }

        void startPage() throws IOException {
            PDPage page = new PDPage(pageSize);
            document.addPage(page);
            stream = new PDPageContentStream(document, page);
            y = pageSize.getHeight() - margin;
        }

        void endPage() throws IOException {
            stream.close();
        }
    }
}
