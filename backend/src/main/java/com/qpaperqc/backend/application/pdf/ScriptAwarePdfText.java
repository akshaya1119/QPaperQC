package com.qpaperqc.backend.application.pdf;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Script-aware text measuring, wrapping and drawing for PDFBox exports. Manuscripts are
 * multi-lingual (design spec — Hindi/Gujarati/Marathi alongside English), and exported error text
 * can embed the actual extracted question/option text in whatever script that was — a single
 * Latin-only font (PDFBox's standard 14 fonts only cover WinAnsiEncoding) throws on the first
 * Devanagari or Gujarati character it hits. Every string is split into same-script runs and each
 * run drawn with whichever embedded Noto font actually has those glyphs, falling back to Latin/
 * Noto Sans for everything else (digits, punctuation, English).
 *
 * <p>Shared by the Error Report export and the Error Processing screen's PDF download.
 */
public final class ScriptAwarePdfText {

    private ScriptAwarePdfText() {
    }

    /**
     * What a PDF needs to write text: the embedded Latin font for English-only lines (kept as real,
     * selectable text), and the shaping renderer for any line with Indian-script text — PDFBox
     * can't shape Devanagari / Gujarati itself (it would put the ि sign after its letter and split
     * conjuncts), so those lines are drawn by {@link ShapedPdfText}. Load once per PDF document.
     */
    public record Fonts(PDFont latin, ShapedPdfText shaped) {

        public static Fonts load(PDDocument document) throws IOException {
            try (InputStream in = ScriptAwarePdfText.class.getResourceAsStream("/fonts/NotoSans.ttf")) {
                if (in == null) {
                    throw new IOException("Missing bundled font resource: /fonts/NotoSans.ttf");
                }
                return new Fonts(PDType0Font.load(document, in), new ShapedPdfText(document, null));
            }
        }
    }

    /** Draws one line with its baseline at {@code y}, in the stream's current fill colour. */
    public static void drawLine(PDPageContentStream stream, Fonts fonts, String line, float x, float y, float fontSize)
            throws IOException {
        if (line == null || line.isEmpty()) {
            return;
        }
        if (needsShaping(line)) {
            fonts.shaped().drawPlainLine(stream, line, fontSize, x, y, null);
            return;
        }
        stream.setFont(fonts.latin(), fontSize);
        stream.beginText();
        stream.newLineAtOffset(x, y);
        stream.showText(line);
        stream.endText();
    }

    /**
     * Greedy word wrap, measuring each candidate line as a sum of per-script-run widths so a
     * Devanagari/Gujarati word measures against its own font's metrics, not Latin's. A single
     * word wider than {@code maxWidth} (a long unbroken token) is hard-broken so it can't spill
     * past a table cell's border.
     */
    public static List<String> wrapText(Fonts fonts, String text, float fontSize, float maxWidth) {
        if (text == null || text.isBlank()) {
            return List.of("");
        }
        List<String> lines = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String word : text.split("\\s+")) {
            String candidate = current.isEmpty() ? word : current + " " + word;
            if (lineWidth(fonts, candidate, fontSize) <= maxWidth) {
                current = new StringBuilder(candidate);
                continue;
            }
            if (!current.isEmpty()) {
                lines.add(current.toString());
                current = new StringBuilder();
            }
            if (lineWidth(fonts, word, fontSize) <= maxWidth) {
                current.append(word);
                continue;
            }
            List<String> pieces = hardBreak(fonts, word, fontSize, maxWidth);
            lines.addAll(pieces.subList(0, pieces.size() - 1));
            current.append(pieces.get(pieces.size() - 1));
        }
        if (!current.isEmpty()) {
            lines.add(current.toString());
        }
        return lines.isEmpty() ? List.of("") : lines;
    }

    public static float lineWidth(Fonts fonts, String text, float fontSize) {
        if (text == null || text.isEmpty()) {
            return 0f;
        }
        if (needsShaping(text)) {
            return ShapedPdfText.plainLineWidth(text, fontSize);
        }
        try {
            return fonts.latin().getStringWidth(text) / 1000f * fontSize;
        } catch (IOException | IllegalArgumentException e) {
            return ShapedPdfText.plainLineWidth(text, fontSize);
        }
    }

    /** Lines with Indian-script (or any other) text the Latin font can't write go through the
     * shaping renderer; English lines, dashes and arrows included, stay real text. */
    private static boolean needsShaping(String text) {
        return !ShapedPdfText.isPlainLatin(text);
    }

    /** Never splits right before a combining mark (a Devanagari/Gujarati vowel sign or virama),
     * so a break can't detach a matra from the consonant it belongs to. */
    private static List<String> hardBreak(Fonts fonts, String word, float fontSize, float maxWidth) {
        List<String> pieces = new ArrayList<>();
        int start = 0;
        int lastSafeBreak = -1;
        for (int i = 1; i <= word.length(); i++) {
            if (i < word.length() && isCombiningMark(word.charAt(i))) {
                continue;
            }
            if (lineWidth(fonts, word.substring(start, i), fontSize) > maxWidth && lastSafeBreak > start) {
                pieces.add(word.substring(start, lastSafeBreak));
                start = lastSafeBreak;
            }
            lastSafeBreak = i;
        }
        pieces.add(word.substring(start));
        return pieces;
    }

    private static boolean isCombiningMark(char c) {
        int type = Character.getType(c);
        return type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK;
    }
}
