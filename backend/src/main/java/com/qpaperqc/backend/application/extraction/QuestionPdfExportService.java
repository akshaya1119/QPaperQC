package com.qpaperqc.backend.application.extraction;

import com.qpaperqc.backend.application.pdf.ShapedPdfText;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.springframework.stereotype.Service;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The manuscript's questions as a PDF — the same rows as the questions Excel
 * ({@link QuestionExcelExportService}): bilingual papers side by side as printed, a passage just
 * before its first question, a shared figure just after it. Built from the saved questions, so it
 * includes every Paper QC addition and Question QC correction. A gridded A4 landscape table; text is
 * shaped and drawn by {@link ShapedPdfText} so Hindi and Gujarati read correctly.
 */
@Service
public class QuestionPdfExportService {

    /** What the title block says about the manuscript. */
    public record Header(String manuscriptName, String details) {
    }

    /** One side of a row: a question, or a passage / figure. */
    private record Side(QuestionRow question, QuestionGroupRow group) {
    }

    private record Row(Side left, Side right) {
    }

    /** A cell's content laid out as lines, each with its own left indent — so a row can be split
     * between pages at any line. A non-flowing line (an option's "(A)") is drawn on the same line as
     * the one before it and takes no height of its own. */
    private record PlacedLine(float indent, ShapedPdfText.Line line, float lineHeight, boolean flows) {
        float height() {
            return flows ? ShapedPdfText.lineHeightOf(line, lineHeight) : 0;
        }
    }

    private static final PDRectangle PAGE = new PDRectangle(PDRectangle.A4.getHeight(), PDRectangle.A4.getWidth());
    private static final float MARGIN = 30;
    private static final float PAD = 6;
    private static final float TEXT = 10;
    private static final float SMALL = 8;
    private static final Color INK = new Color(0x1d, 0x23, 0x2e);
    private static final Color MUTED = new Color(0x5b, 0x63, 0x70);
    private static final Color ACCENT = new Color(0x1f, 0x64, 0x68);
    private static final Color GRID = new Color(0xb8, 0xc2, 0xc6);
    private static final Color HEAD_FILL = new Color(0xe3, 0xef, 0xf0);
    private static final Color GROUP_FILL = new Color(0xf6, 0xf3, 0xe8);

    private final EquationImageRenderer equationImageRenderer;

    public QuestionPdfExportService(EquationImageRenderer equationImageRenderer) {
        this.equationImageRenderer = equationImageRenderer;
    }

    public byte[] export(List<QuestionRow> inputRows, List<QuestionGroupRow> inputGroups, Header header) {
        List<QuestionRow> rows = inputRows == null ? List.of() : inputRows;
        Map<String, QuestionGroupRow> groups = new LinkedHashMap<>();
        for (QuestionGroupRow group : inputGroups == null ? List.<QuestionGroupRow>of() : inputGroups) {
            groups.putIfAbsent(groupKey(group.groupRef(), group.language()), group);
        }
        boolean bilingual = isBilingual(rows);
        List<Row> layout = bilingual ? bilingualRows(rows, groups) : singleRows(rows, groups);

        try (PDDocument document = new PDDocument()) {
            ShapedPdfText text = new ShapedPdfText(document, equationImageRenderer);
            new Writer(document, text, bilingual, header).write(layout);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Failed to generate the questions PDF", e);
        }
    }

    // ---------------------------------------------------------------- rows (as in the Excel)

    private static boolean isBilingual(List<QuestionRow> rows) {
        return rows.stream().anyMatch(r -> "ENGLISH".equalsIgnoreCase(r.language()))
                && rows.stream().anyMatch(r -> "HINDI".equalsIgnoreCase(r.language()));
    }

    private static List<Row> singleRows(List<QuestionRow> rows, Map<String, QuestionGroupRow> groups) {
        List<Row> result = new ArrayList<>();
        String currentRef = null;
        for (QuestionRow row : rows) {
            String ref = row.groupRef();
            boolean first = ref != null && !ref.equals(currentRef);
            currentRef = ref;
            QuestionGroupRow group = ref == null ? null : findGroup(groups, ref, row.language());
            if (first && group != null && isPassage(group)) {
                result.add(new Row(new Side(null, group), null));
            }
            result.add(new Row(new Side(row, null), null));
            if (first && group != null && !isPassage(group)) {
                result.add(new Row(new Side(null, group), null));
            }
        }
        return result;
    }

    private static List<Row> bilingualRows(List<QuestionRow> rows, Map<String, QuestionGroupRow> groups) {
        List<Row> result = new ArrayList<>();
        if (TwoColumnRows.hasLayout(rows)) {
            Map<String, QuestionRow> firstOfGroup = new LinkedHashMap<>();
            for (QuestionRow q : rows) {
                if (q.groupRef() != null) {
                    firstOfGroup.putIfAbsent(q.groupRef() + "|" + q.language(), q);
                }
            }
            for (TwoColumnRows.Row pair : TwoColumnRows.build(rows)) {
                QuestionGroupRow[] before = new QuestionGroupRow[2];
                QuestionGroupRow[] after = new QuestionGroupRow[2];
                QuestionRow[] sides = {pair.left(), pair.right()};
                for (int side = 0; side < 2; side++) {
                    QuestionRow q = sides[side];
                    if (q == null || q.groupRef() == null || firstOfGroup.get(q.groupRef() + "|" + q.language()) != q) {
                        continue;
                    }
                    QuestionGroupRow group = findGroup(groups, q.groupRef(), q.language());
                    if (group != null) {
                        (isPassage(group) ? before : after)[side] = group;
                    }
                }
                addGroupRow(result, before);
                result.add(new Row(side(pair.left()), side(pair.right())));
                addGroupRow(result, after);
            }
            return result;
        }
        // Older extractions without layout information: English and Hindi copies matched by number.
        Map<String, QuestionRow> english = new LinkedHashMap<>();
        Map<String, QuestionRow> hindi = new LinkedHashMap<>();
        Set<String> keys = new LinkedHashSet<>();
        for (QuestionRow row : rows) {
            String key = ExtractionConsistencyCheck.numberKey(row.questionNumber());
            if ("ENGLISH".equalsIgnoreCase(row.language())) {
                english.putIfAbsent(key, row);
            } else if ("HINDI".equalsIgnoreCase(row.language())) {
                hindi.putIfAbsent(key, row);
            }
            keys.add(key);
        }
        String currentRef = null;
        for (String key : keys) {
            QuestionRow en = english.get(key);
            QuestionRow hi = hindi.get(key);
            String ref = en != null && en.groupRef() != null ? en.groupRef() : hi != null ? hi.groupRef() : null;
            boolean first = ref != null && !ref.equals(currentRef);
            currentRef = ref;
            QuestionGroupRow enGroup = ref == null ? null : groups.get(groupKey(ref, "ENGLISH"));
            QuestionGroupRow hiGroup = ref == null ? null : groups.get(groupKey(ref, "HINDI"));
            QuestionGroupRow any = enGroup != null ? enGroup : hiGroup;
            if (first && any != null && isPassage(any)) {
                result.add(new Row(groupSide(enGroup), groupSide(hiGroup)));
            }
            result.add(new Row(side(en), side(hi)));
            if (first && any != null && !isPassage(any)) {
                result.add(new Row(groupSide(enGroup), groupSide(hiGroup)));
            }
        }
        return result;
    }

    private static void addGroupRow(List<Row> result, QuestionGroupRow[] sides) {
        if (sides[0] != null || sides[1] != null) {
            result.add(new Row(groupSide(sides[0]), groupSide(sides[1])));
        }
    }

    private static Side side(QuestionRow q) {
        return q == null ? null : new Side(q, null);
    }

    private static Side groupSide(QuestionGroupRow g) {
        return g == null ? null : new Side(null, g);
    }

    private static QuestionGroupRow findGroup(Map<String, QuestionGroupRow> groups, String ref, String language) {
        QuestionGroupRow exact = groups.get(groupKey(ref, language));
        return exact != null ? exact : groups.values().stream().filter(g -> ref.equals(g.groupRef())).findFirst().orElse(null);
    }

    private static boolean isPassage(QuestionGroupRow group) {
        return "PASSAGE".equals(group.kind()) || "SECTION".equals(group.kind()); // both go before their questions
    }

    private static String groupKey(String ref, String language) {
        return ref + "|" + (language == null ? "" : language.toUpperCase());
    }

    // ---------------------------------------------------------------- drawing

    private final class Writer {
        private final PDDocument document;
        private final ShapedPdfText text;
        private final boolean bilingual;
        private final Header header;
        private final float tableWidth = PAGE.getWidth() - 2 * MARGIN;
        private final float columnWidth;
        private PDPageContentStream stream;
        private float y;
        private float pageStartY;
        private int pageNumber;

        Writer(PDDocument document, ShapedPdfText text, boolean bilingual, Header header) {
            this.document = document;
            this.text = text;
            this.bilingual = bilingual;
            this.header = header;
            this.columnWidth = bilingual ? tableWidth / 2 : tableWidth;
        }

        void write(List<Row> rows) throws IOException {
            newPage(true);
            if (rows.isEmpty()) {
                text.draw(stream, text.layout("No questions.", TEXT, tableWidth, MUTED), MARGIN, y);
            }
            for (Row row : rows) {
                List<PlacedLine> left = content(row.left());
                List<PlacedLine> right = bilingual ? content(row.right()) : List.of();
                Color fill = isGroup(row.left()) || isGroup(row.right()) ? GROUP_FILL : null;
                drawRow(left, right, fill);
            }
            stream.close();
        }

        private boolean isGroup(Side side) {
            return side != null && side.group() != null;
        }

        /** Draws a row — on the next page if it doesn't fit here; a row taller than a whole page
         * (a long passage) continues line by line onto the following pages. */
        private void drawRow(List<PlacedLine> left, List<PlacedLine> right, Color fill) throws IOException {
            int li = 0;
            int ri = 0;
            boolean first = true;
            while (first || li < left.size() || ri < right.size()) {
                float available = y - MARGIN - 2 * PAD;
                float needed = Math.max(remaining(left, li), remaining(right, ri));
                // Start on a fresh page only when that lets the whole row fit; a row taller than any
                // page (a long passage) starts here and continues on the next pages.
                if (first && needed > available && y < pageStartY && needed <= pageCapacity()) {
                    newPage(false);
                    available = y - MARGIN - 2 * PAD;
                }
                int lEnd = take(left, li, available);
                int rEnd = take(right, ri, available);
                float height = Math.max(sum(left, li, lEnd), sum(right, ri, rEnd)) + 2 * PAD;
                float top = y;
                if (fill != null) {
                    stream.setNonStrokingColor(fill);
                    stream.addRect(MARGIN, top - height, tableWidth, height);
                    stream.fill();
                }
                drawLines(left, li, lEnd, MARGIN + PAD, top - PAD);
                drawLines(right, ri, rEnd, MARGIN + columnWidth + PAD, top - PAD);
                grid(top, height);
                y = top - height;
                li = lEnd;
                ri = rEnd;
                first = false;
                if (li < left.size() || ri < right.size()) {
                    newPage(false);
                }
            }
        }

        private float pageCapacity() {
            return PAGE.getHeight() - 2 * MARGIN - 18 - 2 * PAD;
        }

        private float remaining(List<PlacedLine> lines, int from) {
            return sum(lines, from, lines.size());
        }

        private float sum(List<PlacedLine> lines, int from, int to) {
            float total = 0;
            for (int i = from; i < to; i++) {
                total += lines.get(i).height();
            }
            return total;
        }

        /** How many lines from {@code from} fit in {@code space} (at least one, so a row always moves on). */
        private int take(List<PlacedLine> lines, int from, float space) {
            int end = from;
            float used = 0;
            while (end < lines.size() && (used + lines.get(end).height() <= space || end == from)) {
                used += lines.get(end).height();
                end++;
            }
            // Keep an option's label with its first line.
            while (end < lines.size() && !lines.get(end).flows()) {
                end++;
            }
            return end;
        }

        private void drawLines(List<PlacedLine> lines, int from, int to, float x, float top) throws IOException {
            float cursor = top;
            float previousTop = top;
            for (int i = from; i < to; i++) {
                PlacedLine placed = lines.get(i);
                if (placed.flows()) {
                    previousTop = cursor;
                    cursor = text.drawLine(stream, placed.line(), placed.lineHeight(), x + placed.indent(), cursor);
                } else {
                    text.drawLine(stream, placed.line(), placed.lineHeight(), x + placed.indent(), previousTop);
                }
            }
        }

        private void grid(float top, float height) throws IOException {
            stream.setStrokingColor(GRID);
            stream.setLineWidth(0.6f);
            stream.addRect(MARGIN, top - height, tableWidth, height);
            if (bilingual) {
                stream.moveTo(MARGIN + columnWidth, top);
                stream.lineTo(MARGIN + columnWidth, top - height);
            }
            stream.stroke();
        }

        /** A cell's lines: a small heading (Q no. · language · group), the text, then the options. */
        private List<PlacedLine> content(Side side) {
            List<PlacedLine> lines = new ArrayList<>();
            if (side == null) {
                return lines;
            }
            float width = columnWidth - 2 * PAD;
            if (side.group() != null) {
                QuestionGroupRow g = side.group();
                String label = g.groupRef() + ("SECTION".equals(g.kind()) ? " · Section"
                        : isPassage(g) ? " · Passage" : " · Shared figure")
                        + (g.language() == null ? "" : " · " + title(g.language()));
                add(lines, 0, text.layout(label, SMALL, width, ACCENT));
                if (g.heading() != null && !g.heading().isBlank()) {
                    add(lines, 0, text.layout(g.heading(), TEXT, width, INK));
                }
                String body = isPassage(g) ? g.text()
                        : "[Figure — see manuscript page " + (g.pageNumber() == null ? "?" : g.pageNumber()) + "]";
                add(lines, 0, text.layout(body == null ? "" : body, TEXT, width, isPassage(g) ? INK : MUTED));
                return lines;
            }
            QuestionRow q = side.question();
            String label = "Q" + q.questionNumber()
                    + (q.language() == null ? "" : " · " + title(q.language()))
                    + (q.groupRef() == null ? "" : " · " + q.groupRef());
            add(lines, 0, text.layout(label, SMALL, width, ACCENT));
            add(lines, 0, text.layout(q.question(), TEXT, width, INK));
            List<String> options = q.options() == null ? List.of() : q.options();
            List<String> labels = q.optionLabels() == null ? List.of() : q.optionLabels();
            float labelWidth = ShapedPdfText.advance("(D) ", TEXT);
            for (int i = 0; i < options.size(); i++) {
                String mark = i < labels.size() && labels.get(i) != null && !labels.get(i).isBlank()
                        ? labels.get(i) : String.valueOf((char) ('A' + i));
                ShapedPdfText.Block markBlock = text.layout("(" + mark + ")", TEXT, labelWidth, MUTED);
                ShapedPdfText.Block body = text.layout(options.get(i), TEXT, width - labelWidth, INK);
                // The text hangs to the right of its label; the label sits on the text's first line.
                int firstBodyLine = lines.size();
                add(lines, labelWidth, body);
                if (lines.size() > firstBodyLine && !markBlock.lines().isEmpty()) {
                    float firstHeight = ShapedPdfText.lineHeightOf(lines.get(firstBodyLine).line(), body.lineHeight());
                    lines.add(firstBodyLine + 1, new PlacedLine(0, markBlock.lines().get(0), firstHeight, false));
                }
            }
            if (q.correctAnswer() != null && !q.correctAnswer().isBlank()) {
                add(lines, 0, text.layout("Answer key: " + q.correctAnswer(), SMALL, width, MUTED));
            }
            return lines;
        }

        private void add(List<PlacedLine> lines, float indent, ShapedPdfText.Block block) {
            for (ShapedPdfText.Line line : block.lines()) {
                lines.add(new PlacedLine(indent, line, block.lineHeight(), true));
            }
        }

        private void newPage(boolean firstPage) throws IOException {
            if (stream != null) {
                stream.close();
            }
            PDPage page = new PDPage(PAGE);
            document.addPage(page);
            stream = new PDPageContentStream(document, page);
            pageNumber++;
            y = PAGE.getHeight() - MARGIN;
            if (firstPage) {
                y = text.draw(stream, text.layout(header.manuscriptName(), 14, tableWidth, INK), MARGIN, y);
                y = text.draw(stream, text.layout(header.details(), SMALL + 1, tableWidth, MUTED), MARGIN, y);
                y = text.draw(stream, text.layout("Corrected copy — the questions as saved after Paper QC and Question QC. Generated "
                        + OffsetDateTime.now().format(DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm")) + ".",
                        SMALL + 1, tableWidth, MUTED), MARGIN, y);
                y -= 8;
            }
            text.draw(stream, text.layout("Page " + pageNumber, SMALL, 80, MUTED), PAGE.getWidth() - MARGIN - 40, MARGIN - 6);
            // Column headings on every page.
            float h = 18;
            stream.setNonStrokingColor(HEAD_FILL);
            stream.addRect(MARGIN, y - h, tableWidth, h);
            stream.fill();
            String[] titles = bilingual ? new String[] {"Left / English", "Right / Hindi"} : new String[] {"Question"};
            for (int i = 0; i < titles.length; i++) {
                text.draw(stream, text.layout(titles[i], SMALL, columnWidth, MUTED), MARGIN + i * columnWidth + PAD, y - 3);
            }
            grid(y, h);
            y -= h;
            pageStartY = y;
        }
    }

    private static String title(String language) {
        return language.isEmpty() ? language : language.charAt(0) + language.substring(1).toLowerCase();
    }
}
