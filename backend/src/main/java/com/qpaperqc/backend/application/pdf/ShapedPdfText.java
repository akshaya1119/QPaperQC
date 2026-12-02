package com.qpaperqc.backend.application.pdf;

import com.qpaperqc.backend.application.extraction.EquationImageRenderer;
import com.qpaperqc.backend.application.extraction.LatexSegment;
import com.qpaperqc.backend.application.extraction.LatexSegmentParser;
import org.apache.pdfbox.pdmodel.PDDocument;

import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.util.Matrix;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import java.awt.Color;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.font.FontRenderContext;
import java.awt.font.TextAttribute;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.PathIterator;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.text.AttributedString;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Draws multi-lingual text into a PDF with correct Indian-script shaping. PDFBox writes glyphs one
 * by one with no shaping, so Devanagari / Gujarati come out broken (the ि sign after its letter,
 * conjuncts split). Here each word is shaped by Java's own text engine ({@link TextLayout}) and
 * drawn as its glyph outlines — vector, crisp at any zoom, and spelled exactly as typed. The text is
 * not selectable in the PDF; the Excel export is the editable copy.
 *
 * <p>Cell text may carry $…$ maths (drawn as an equation image) and &lt;u&gt;…&lt;/u&gt; underlining.
 */
public final class ShapedPdfText {

    private static final FontRenderContext FRC = new FontRenderContext(null, true, true);
    private static final Pattern UNDERLINE = Pattern.compile("<u>(.*?)</u>", Pattern.DOTALL);

    private static final Font LATIN = load("/fonts/NotoSans.ttf");
    private static final Font DEVANAGARI = load("/fonts/NotoSansDevanagari.ttf");
    private static final Font GUJARATI = load("/fonts/NotoSansGujarati.ttf");

    private final PDDocument document;
    private final EquationImageRenderer equations;
    /** Each distinct word's shape is stored once in the PDF and reused wherever it appears — a
     * paper repeats its common words (के, में, है, the, of) constantly, so this keeps files small. */
    private final Map<String, PDFormXObject> wordShapes = new HashMap<>();

    public ShapedPdfText(PDDocument document, EquationImageRenderer equations) {
        this.document = document;
        this.equations = equations;
    }

    /** A word (or equation) placed on a line. */
    private record Piece(String text, boolean underline, PDImageXObject image, float width, float imageHeight,
                         boolean glued) {
        boolean isImage() {
            return image != null;
        }
    }

    public record Line(List<Piece> pieces, float size, Color color) {
    }

    /** Text laid out to a width: its lines and total height. */
    public record Block(List<Line> lines, float lineHeight) {
        public float height() {
            float h = 0;
            for (Line line : lines) {
                h += lineHeightOf(line, lineHeight);
            }
            return h;
        }
    }

    public static float lineHeightOf(Line line, float lineHeight) {
        float tallest = lineHeight;
        for (Piece p : line.pieces()) {
            if (p.isImage()) {
                tallest = Math.max(tallest, p.imageHeight() + line.size() * 0.4f);
            }
        }
        return tallest;
    }

    /** Wraps {@code text} (line breaks kept) to {@code maxWidth} at {@code size} points. */
    public Block layout(String text, float size, float maxWidth, Color color) {
        List<Line> lines = new ArrayList<>();
        float lineHeight = size * 1.45f;
        String value = text == null ? "" : text;
        for (String paragraph : value.split("\n", -1)) {
            List<Piece> pieces = pieces(paragraph, size);
            List<Piece> current = new ArrayList<>();
            float used = 0;
            float space = advance(" ", size);
            for (Piece piece : pieces) {
                float needed = (current.isEmpty() || piece.glued() ? 0 : space) + piece.width();
                if (!current.isEmpty() && used + needed > maxWidth) {
                    lines.add(new Line(current, size, color));
                    current = new ArrayList<>();
                    used = 0;
                    needed = piece.width();
                }
                current.add(piece);
                used += needed;
            }
            lines.add(new Line(current, size, color));
        }
        return new Block(lines, lineHeight);
    }

    /** Draws a laid-out block with its first line's top at {@code top}. Returns the bottom. */
    public float draw(PDPageContentStream stream, Block block, float x, float top) throws IOException {
        float y = top;
        for (Line line : block.lines()) {
            y = drawLine(stream, line, block.lineHeight(), x, y);
        }
        return y;
    }

    /** Draws one line with its top at {@code top}. Returns the line's bottom. */
    public float drawLine(PDPageContentStream stream, Line line, float lineHeight, float x, float top) throws IOException {
        float y = top;
        {
            float height = lineHeightOf(line, lineHeight);
            float baseline = y - height + line.size() * 0.42f;
            float cursor = x;
            float space = advance(" ", line.size());
            for (int i = 0; i < line.pieces().size(); i++) {
                Piece piece = line.pieces().get(i);
                if (i > 0 && !piece.glued()) {
                    cursor += space;
                }
                if (piece.isImage()) {
                    float bottom = baseline - line.size() * 0.25f;
                    stream.drawImage(piece.image(), cursor, bottom, piece.width(), piece.imageHeight());
                } else {
                    drawWord(stream, piece.text(), line.size(), cursor, baseline, line.color());
                    if (piece.underline()) {
                        stream.setStrokingColor(line.color());
                        stream.setLineWidth(Math.max(0.5f, line.size() * 0.06f));
                        stream.moveTo(cursor, baseline - line.size() * 0.15f);
                        stream.lineTo(cursor + piece.width(), baseline - line.size() * 0.15f);
                        stream.stroke();
                    }
                }
                cursor += piece.width();
            }
            y -= height;
        }
        return y;
    }

    // ---------------------------------------------------------------- pieces

    /** Whether the text just split into pieces ended in a space — the next piece is glued to it
     * when not ("<u>something</u>." keeps its full stop, "$x$?" its question mark). */
    private boolean endedWithSpace = true;

    private List<Piece> pieces(String paragraph, float size) {
        List<Piece> pieces = new ArrayList<>();
        endedWithSpace = true;
        for (LatexSegment segment : LatexSegmentParser.parse(paragraph.stripTrailing())) {
            if (segment.isMath()) {
                Piece equation = equation(segment.text(), size, !endedWithSpace && !pieces.isEmpty());
                if (equation != null) {
                    pieces.add(equation);
                    endedWithSpace = false;
                    continue;
                }
                addWords(pieces, "$" + segment.text() + "$", size); // unreadable LaTeX: show it as typed
            } else {
                addWords(pieces, segment.text(), size);
            }
        }
        return pieces;
    }

    /** Splits text into words, keeping which ones were marked as underlined. */
    private void addWords(List<Piece> pieces, String text, float size) {
        Matcher m = UNDERLINE.matcher(text);
        int at = 0;
        while (m.find()) {
            addPlainWords(pieces, text.substring(at, m.start()), size, false);
            addPlainWords(pieces, m.group(1), size, true);
            at = m.end();
        }
        addPlainWords(pieces, text.substring(at), size, false);
    }

    private void addPlainWords(List<Piece> pieces, String text, float size, boolean underline) {
        if (text.isEmpty()) {
            return;
        }
        boolean glue = !endedWithSpace && !pieces.isEmpty() && !Character.isWhitespace(text.charAt(0));
        for (String word : text.split("[ \\t]+")) {
            if (!word.isEmpty()) {
                pieces.add(new Piece(word, underline, null, advance(word, size), 0, glue));
                glue = false;
            }
        }
        endedWithSpace = Character.isWhitespace(text.charAt(text.length() - 1));
    }

    private Piece equation(String latex, float size, boolean glued) {
        if (equations == null) {
            return null;
        }
        try {
            BufferedImage png = equations.renderPng(latex);
            PDImageXObject image = LosslessFactory.createFromImage(document, png);
            // Rendered at 64 pt per em; scale so the equation's text matches the surrounding size.
            float scale = size / (16f * EquationImageRenderer.SUPERSAMPLE_FACTOR);
            return new Piece(latex, false, image, png.getWidth() * scale, png.getHeight() * scale, glued);
        } catch (RuntimeException | IOException e) {
            return null;
        }
    }

    // ---------------------------------------------------------------- shaping

    /** The word with each character in a font that has it — Latin, Devanagari, Gujarati, else the
     * system's fallback (e.g. Urdu). */
    private static AttributedString styled(String text, float size) {
        AttributedString styled = new AttributedString(text);
        int start = 0;
        while (start < text.length()) {
            Font font = fontFor(text.codePointAt(start));
            int end = start + Character.charCount(text.codePointAt(start));
            while (end < text.length() && fontFor(text.codePointAt(end)) == font) {
                end += Character.charCount(text.codePointAt(end));
            }
            styled.addAttribute(TextAttribute.FONT, font.deriveFont(size), start, end);
            start = end;
        }
        return styled;
    }

    private static Font fontFor(int codePoint) {
        if (codePoint >= 0x0900 && codePoint <= 0x097F || codePoint >= 0xA8E0 && codePoint <= 0xA8FF) {
            return DEVANAGARI;
        }
        if (codePoint >= 0x0A80 && codePoint <= 0x0AFF) {
            return GUJARATI;
        }
        if (LATIN.canDisplay(codePoint)) {
            return LATIN;
        }
        if (DEVANAGARI.canDisplay(codePoint)) {
            return DEVANAGARI;
        }
        return FALLBACK;
    }

    private static final Font FALLBACK = new Font(Font.SANS_SERIF, Font.PLAIN, 12);

    private static TextLayout shape(String text, float size) {
        return new TextLayout(styled(text, size).getIterator(), FRC);
    }

    public static float advance(String text, float size) {
        if (text == null || text.isEmpty()) {
            return 0;
        }
        return shape(text, size).getAdvance();
    }

    /**
     * Draws a plain line of text (no maths / underline markup) word by word with its baseline at
     * {@code baseline}, in {@code color} — or the stream's current fill colour when null.
     */
    public void drawPlainLine(PDPageContentStream stream, String text, float size, float x, float baseline, Color color)
            throws IOException {
        float cursor = x;
        float space = advance(" ", size);
        for (String word : text.split(" ", -1)) {
            if (!word.isEmpty()) {
                drawWord(stream, word, size, cursor, baseline, color);
                cursor += advance(word, size);
            }
            cursor += space;
        }
    }

    /** True when every character is one the Latin font has and no shaping is needed — such text
     * can be written as ordinary PDF text. */
    public static boolean isPlainLatin(String text) {
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (cp >= 0x0590 && cp < 0x1E00 || !LATIN.canDisplay(cp)) {
                return false;
            }
            i += Character.charCount(cp);
        }
        return true;
    }

    /** The width {@link #drawPlainLine} gives a line. */
    public static float plainLineWidth(String text, float size) {
        float width = 0;
        float space = advance(" ", size);
        String[] words = text.split(" ", -1);
        for (int i = 0; i < words.length; i++) {
            width += advance(words[i], size) + (i < words.length - 1 ? space : 0);
        }
        return width;
    }

    /** Draws a word in the current colour from its stored shape, storing it on first use. */
    private void drawWord(PDPageContentStream stream, String word, float size, float x, float baseline, Color color)
            throws IOException {
        String key = size + "|" + word;
        PDFormXObject form = wordShapes.get(key);
        if (form == null) {
            java.awt.Shape outline = shape(word, size).getOutline(new AffineTransform());
            Rectangle2D bounds = outline.getBounds2D();
            if (bounds.isEmpty()) {
                return;
            }
            byte[] ops = outlineOperators(outline).getBytes(java.nio.charset.StandardCharsets.US_ASCII);
            form = new PDFormXObject(new PDStream(document, new java.io.ByteArrayInputStream(ops), COSName.FLATE_DECODE));
            form.setBBox(new PDRectangle((float) bounds.getMinX() - 1, (float) -bounds.getMaxY() - 1,
                    (float) bounds.getWidth() + 2, (float) bounds.getHeight() + 2));
            wordShapes.put(key, form);
        }
        stream.saveGraphicsState();
        if (color != null) {
            stream.setNonStrokingColor(color);
        }
        stream.transform(Matrix.getTranslateInstance(x, baseline));
        stream.drawForm(form);
        stream.restoreGraphicsState();
    }

    /** The PDF path operators that fill a Java2D outline (y down from the baseline) in PDF space
     * (y up). Coordinates are rounded to 1/100 pt — far below what can be seen. */
    private static String outlineOperators(java.awt.Shape outline) {
        StringBuilder ops = new StringBuilder();
        PathIterator it = outline.getPathIterator(null);
        float[] c = new float[6];
        float lastX = 0;
        float lastY = 0;
        while (!it.isDone()) {
            int type = it.currentSegment(c);
            switch (type) {
                case PathIterator.SEG_MOVETO -> {
                    point(ops, c[0], c[1]).append("m\n");
                    lastX = c[0];
                    lastY = c[1];
                }
                case PathIterator.SEG_LINETO -> {
                    point(ops, c[0], c[1]).append("l\n");
                    lastX = c[0];
                    lastY = c[1];
                }
                case PathIterator.SEG_QUADTO -> {
                    // Quadratic → cubic: control points 2/3 of the way to the quad control point.
                    point(ops, lastX + 2f / 3f * (c[0] - lastX), lastY + 2f / 3f * (c[1] - lastY));
                    point(ops, c[2] + 2f / 3f * (c[0] - c[2]), c[3] + 2f / 3f * (c[1] - c[3]));
                    point(ops, c[2], c[3]).append("c\n");
                    lastX = c[2];
                    lastY = c[3];
                }
                case PathIterator.SEG_CUBICTO -> {
                    point(ops, c[0], c[1]);
                    point(ops, c[2], c[3]);
                    point(ops, c[4], c[5]).append("c\n");
                    lastX = c[4];
                    lastY = c[5];
                }
                case PathIterator.SEG_CLOSE -> ops.append("h\n");
                default -> {
                }
            }
            it.next();
        }
        ops.append(it.getWindingRule() == PathIterator.WIND_EVEN_ODD ? "f*\n" : "f\n");
        return ops.toString();
    }

    private static StringBuilder point(StringBuilder ops, float x, float y) {
        return ops.append(number(x)).append(' ').append(number(-y)).append(' ');
    }

    private static String number(float value) {
        float rounded = Math.round(value * 100f) / 100f;
        if (rounded == (long) rounded) {
            return Long.toString((long) rounded);
        }
        return new java.math.BigDecimal(Float.toString(rounded)).stripTrailingZeros().toPlainString();
    }

    private static Font load(String resource) {
        try (InputStream in = ShapedPdfText.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("Missing bundled font resource: " + resource);
            }
            return Font.createFont(Font.TRUETYPE_FONT, in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (FontFormatException e) {
            throw new IllegalStateException("Unreadable font " + resource, e);
        }
    }
}
