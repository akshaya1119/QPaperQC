package com.qpaperqc.backend.application.jumbling;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;

/**
 * A fixed, simple two-column (Question Number, Correct Answer) bordered PDF for one copy's answer
 * key. Deliberately not reusing {@link JumblingExportService}'s multi-column grid machinery — a
 * fixed two-column table doesn't need that generality, so this is a lighter, dedicated renderer.
 */
final class AnswerKeyPdfRenderer {

    private static final float MARGIN = 50f;
    private static final float TITLE_FONT_SIZE = 14f;
    private static final float HEADER_FONT_SIZE = 11f;
    private static final float BODY_FONT_SIZE = 10f;
    private static final float ROW_HEIGHT = 20f;
    private static final float COL1_WIDTH = 220f;
    private static final float COL2_WIDTH = 220f;
    private static final float TABLE_WIDTH = COL1_WIDTH + COL2_WIDTH;

    private AnswerKeyPdfRenderer() {
    }

    static byte[] render(List<JumblingAnswerKeyService.AnswerRow> rows) {
        PDRectangle pageSize = PDRectangle.A4;
        try (PDDocument document = new PDDocument()) {
            PDFont regularFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDFont boldFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

            PageState state = new PageState(document, pageSize);
            state.startPage();
            drawText(state, "Answer Key", MARGIN, state.y, TITLE_FONT_SIZE, boldFont);
            state.y -= TITLE_FONT_SIZE + 16f;
            state.tableTopY = state.y;
            drawRow(state, "Question Number", "Correct Answer", HEADER_FONT_SIZE, boldFont, true);

            for (JumblingAnswerKeyService.AnswerRow row : rows) {
                if (state.y - ROW_HEIGHT < MARGIN) {
                    finishGrid(state);
                    state.endPage();
                    state.startPage();
                    state.y -= TITLE_FONT_SIZE;
                    state.tableTopY = state.y;
                    drawRow(state, "Question Number", "Correct Answer", HEADER_FONT_SIZE, boldFont, true);
                }
                drawRow(state, row.questionNumber(), row.correctAnswer(), BODY_FONT_SIZE, regularFont, false);
            }
            finishGrid(state);
            state.endPage();

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to generate answer key PDF", e);
        }
    }

    private static void drawRow(PageState state, String col1, String col2, float fontSize, PDFont font, boolean isHeader) throws IOException {
        drawText(state, col1, MARGIN + 6f, state.y - fontSize - 4f, fontSize, font);
        drawText(state, col2, MARGIN + COL1_WIDTH + 6f, state.y - fontSize - 4f, fontSize, font);
        state.y -= ROW_HEIGHT;
        state.stream.moveTo(MARGIN, state.y);
        state.stream.lineTo(MARGIN + TABLE_WIDTH, state.y);
        state.stream.stroke();
        if (isHeader) {
            state.stream.moveTo(MARGIN, state.tableTopY);
            state.stream.lineTo(MARGIN + TABLE_WIDTH, state.tableTopY);
            state.stream.stroke();
        }
    }

    private static void finishGrid(PageState state) throws IOException {
        float[] xs = {MARGIN, MARGIN + COL1_WIDTH, MARGIN + TABLE_WIDTH};
        for (float x : xs) {
            state.stream.moveTo(x, state.tableTopY);
            state.stream.lineTo(x, state.y);
            state.stream.stroke();
        }
    }

    private static void drawText(PageState state, String text, float x, float y, float fontSize, PDFont font) throws IOException {
        state.stream.beginText();
        state.stream.setFont(font, fontSize);
        state.stream.newLineAtOffset(x, y);
        state.stream.showText(text == null ? "" : text);
        state.stream.endText();
    }

    private static final class PageState {
        private final PDDocument document;
        private final PDRectangle pageSize;
        private PDPageContentStream stream;
        private float y;
        private float tableTopY;

        PageState(PDDocument document, PDRectangle pageSize) {
            this.document = document;
            this.pageSize = pageSize;
        }

        void startPage() throws IOException {
            PDPage page = new PDPage(pageSize);
            document.addPage(page);
            stream = new PDPageContentStream(document, page);
            y = pageSize.getHeight() - MARGIN;
        }

        void endPage() throws IOException {
            stream.close();
        }
    }
}
