package com.qpaperqc.backend.application.idml;

import com.qpaperqc.backend.application.jumbling.ExcelJumblingServiceAccess;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRunCopy;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Single-language papers in two columns: a one-column table down each side of every page. */
class TwoColumnIdmlTest {

    private final IdmlTemplateGenerator generator = new IdmlTemplateGenerator(new IdmlSignatureService("test-signing-key"));
    private final IdmlPackageReader reader = new IdmlPackageReader();
    private final JumblingIdmlAssemblyService assembly = new JumblingIdmlAssemblyService();

    private static final double LEFT = IdmlTemplateGenerator.PAGE_TX + IdmlTemplateGenerator.MARGIN;
    private static final double RIGHT = IdmlTemplateGenerator.RIGHT_COLUMN_X;

    private static List<IdmlTemplateGenerator.Question> questions(int n) {
        List<IdmlTemplateGenerator.Question> qs = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            String num = String.format("%02d", i);
            qs.add(new IdmlTemplateGenerator.Question(num, "Sample stem " + num,
                    List.of("Option A", "Option B", "Option C", "Option D"), null, null, false));
        }
        return qs;
    }

    /** n questions estimated at 140pt each, pages of {@code perPage}: 4 fit down a column (560 of 628). */
    private byte[] twoColumnPaper(int n, int perPage) throws IOException {
        List<Integer> pages = new ArrayList<>();
        for (int left = n; left > 0; left -= perPage) {
            pages.add(Math.min(perPage, left));
        }
        return generator.generate(questions(n), IdmlTemplateGenerator.Language.SINGLE, IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.TWO_COLUMN, pages, 0, "txn-2c", "Sample.pdf", null, 12,
                Collections.nCopies(n, 140.0));
    }

    private static Map<String, byte[]> unzip(byte[] idml) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        try (ZipInputStream z = new ZipInputStream(new java.io.ByteArrayInputStream(idml))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                files.put(e.getName(), z.readAllBytes());
            }
        }
        return files;
    }

    private static byte[] zip(Map<String, byte[]> files) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
        }
        return out.toByteArray();
    }

    /** As InDesign saves a laid-out file: every question row with its real height ({@code height}pt). */
    private static byte[] withRowHeights(byte[] idml, double height) throws IOException {
        Map<String, byte[]> files = unzip(idml);
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            if (e.getKey().startsWith("Stories/")) {
                String xml = new String(e.getValue(), StandardCharsets.UTF_8);
                xml = Pattern.compile("(<Row [^>]*MinimumHeight=\"(?!1\")[0-9.]+\")").matcher(xml)
                        .replaceAll(m -> Matcher.quoteReplacement(m.group(1) + " SingleRowHeight=\"" + height + "\""));
                e.setValue(xml.getBytes(StandardCharsets.UTF_8));
            }
        }
        return zip(files);
    }

    /** Per page (in page order): [left table's question numbers, right table's], read from the file. */
    private static List<List<List<String>>> columns(byte[] idml) throws IOException {
        Map<String, byte[]> files = unzip(idml);
        Pattern spreadY = Pattern.compile("<Spread [^>]*ItemTransform=\"1 0 0 1 0 ([\\-0-9.]+)\"");
        Pattern frame = Pattern.compile("<TextFrame [^>]*ParentStory=\"([^\"]*)\"[^>]*ItemTransform=\"1 0 0 1 ([\\-0-9.]+) [\\-0-9.]+\"[^>]*>(.*?)</TextFrame>", Pattern.DOTALL);
        Pattern stem = Pattern.compile("<Content>(\\d+)\\.\\t");
        List<double[]> order = new ArrayList<>();
        List<List<List<String>>> pages = new ArrayList<>();
        Map<Double, List<List<String>>> byY = new java.util.TreeMap<>();
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            if (!e.getKey().startsWith("Spreads/")) {
                continue;
            }
            String xml = new String(e.getValue(), StandardCharsets.UTF_8);
            Matcher sy = spreadY.matcher(xml);
            double y = sy.find() ? Double.parseDouble(sy.group(1)) : 0;
            List<List<String>> page = new ArrayList<>(List.of(new ArrayList<>(), new ArrayList<>()));
            Matcher m = frame.matcher(xml);
            int tables = 0;
            while (m.find()) {
                String story = new String(files.get("Stories/Story_" + m.group(1) + ".xml"), StandardCharsets.UTF_8);
                if (!story.contains("<Table ")) {
                    continue;
                }
                tables++;
                double x = Double.parseDouble(m.group(2));
                int side = Math.abs(x - RIGHT) < 0.5 ? 1 : 0;
                assertTrue(side == 1 || Math.abs(x - LEFT) < 0.5, "a table sits in a column: x=" + x);
                Matcher s = stem.matcher(story);
                while (s.find()) {
                    page.get(side).add(String.format("%02d", Integer.parseInt(s.group(1))));
                }
            }
            if (tables > 0) {
                assertEquals(2, tables, "every two-column page has a left and a right table");
                byY.put(y, page);
            }
        }
        pages.addAll(byY.values());
        return pages;
    }

    private List<String> readingOrder(byte[] idml) throws IOException {
        return reader.parse(idml).contentPages().stream().flatMap(p -> p.questionNumbers().stream()).toList();
    }

    private static List<String> numbers(int from, int to) {
        return IntStream.rangeClosed(from, to).mapToObj(i -> String.format("%02d", i)).toList();
    }

    @Test
    void export_putsATableDownEachSide() throws IOException {
        byte[] paper = twoColumnPaper(8, 8);
        var pages = columns(paper);
        assertEquals(1, pages.size());
        assertEquals(numbers(1, 4), pages.get(0).get(0), "left table");
        assertEquals(numbers(5, 8), pages.get(0).get(1), "right table");
        assertEquals(numbers(1, 8), readingOrder(paper), "import reads the left table, then the right");
        assertTrue(reader.parse(paper).splitQuestions().isEmpty());
    }

    @Test
    void export_anEmptyRightColumnStillHasItsTable() throws IOException {
        byte[] paper = twoColumnPaper(3, 3);
        var pages = columns(paper);
        assertEquals(numbers(1, 3), pages.get(0).get(0));
        assertEquals(List.of(), pages.get(0).get(1), "the right table holds one blank row");
        assertEquals(numbers(1, 3), readingOrder(paper));
    }

    @Test
    void aFullWidthBoxNudgedRightIsNotARightColumnBox() {
        double fullWidth = IdmlTemplateGenerator.FRAME_WIDTH;
        assertFalse(IdmlTemplateGenerator.inRightColumn(LEFT + 30, 0, fullWidth), "nudged one-column box");
        assertTrue(IdmlTemplateGenerator.inRightColumn(RIGHT, 0, (fullWidth - 18) / 2), "real right-column box");
    }

    @Test
    void typedRuleJumbling_splitsTheNewOrderBetweenTheTwoTables() throws IOException {
        byte[] paper = withRowHeights(twoColumnPaper(8, 8), 140);
        JumblingRunCopy copy = new JumblingRunCopy();
        copy.setCopyIndex(1);
        copy.setPageOrder(List.of(1));
        copy.setQuestionOrder(List.of("08", "07", "06", "05", "04", "03", "02", "01"));
        copy.setOptionOrder(List.of());
        byte[] out = assembly.assemble(paper, copy, 0, 0);
        var pages = columns(out);
        assertEquals(numbers(1, 4), pages.get(0).get(0));
        assertEquals(numbers(5, 8), pages.get(0).get(1));
        assertEquals(numbers(1, 8), readingOrder(out));
        // Old Q08 is now Q01, at the top of the left table.
        Map<String, byte[]> files = unzip(out);
        String left = files.values().stream().map(b -> new String(b, StandardCharsets.UTF_8))
                .filter(x -> x.contains("<Content>01.\t")).findFirst().orElseThrow();
        assertTrue(left.contains("<Content>01.\tSample stem 08"), "renumbered in the new order");
    }

    @Test
    void asPerExcel_movesQuestionsAcrossPagesAndKeepsBothTables() throws IOException {
        byte[] paper = withRowHeights(twoColumnPaper(16, 8), 140);
        var measure = assembly.measure(paper, 0, 2);
        assertTrue(measure.twoColumns(), "the donor is recognised as two columns");

        List<String> order = new ArrayList<>(numbers(4, 16));
        order.addAll(numbers(1, 3));
        List<String> errors = new ArrayList<>();
        List<Integer> sizes = ExcelJumblingServiceAccess.plan("B", order, measure, 2, errors);
        assertTrue(errors.isEmpty(), errors.toString());
        assertEquals(List.of(8, 8), sizes);

        JumblingRunCopy copy = new JumblingRunCopy();
        copy.setCopyIndex(1);
        copy.setPageOrder(List.of(1, 2));
        copy.setQuestionOrder(order);
        copy.setPageSizes(sizes);
        copy.setOptionOrder(List.of());
        byte[] out = assembly.assemble(paper, copy, 0, 0);
        var pages = columns(out);
        assertEquals(2, pages.size());
        assertEquals(numbers(1, 4), pages.get(0).get(0));
        assertEquals(numbers(5, 8), pages.get(0).get(1));
        assertEquals(numbers(9, 12), pages.get(1).get(0));
        assertEquals(numbers(13, 16), pages.get(1).get(1));
        assertEquals(numbers(1, 16), readingOrder(out));
        String page1 = unzip(out).values().stream().map(b -> new String(b, StandardCharsets.UTF_8))
                .filter(x -> x.contains("<Content>01.\t")).findFirst().orElseThrow();
        assertTrue(page1.contains("<Content>01.\tSample stem 04"), "Q4 (from page 1) is now Q1");
    }

    @Test
    void asPerExcel_refusesWhenAColumnWouldOverflow() throws IOException {
        byte[] paper = withRowHeights(twoColumnPaper(16, 8), 140);
        var measure = assembly.measure(paper, 0, 2);
        List<String> errors = new ArrayList<>();
        ExcelJumblingServiceAccess.plan("B", numbers(1, 16), measure, 1, errors);
        assertEquals(1, errors.size());
        assertTrue(errors.get(0).contains("each column"), errors.get(0));
    }

    @Test
    void asPerExcel_aColumnLeftEmptyKeepsABlankTable() throws IOException {
        byte[] paper = withRowHeights(twoColumnPaper(8, 4), 140);
        JumblingRunCopy copy = new JumblingRunCopy();
        copy.setCopyIndex(1);
        copy.setPageOrder(List.of(1, 2));
        copy.setQuestionOrder(List.of("05", "06", "07", "08", "01", "02", "03", "04"));
        copy.setPageSizes(List.of(5, 3));
        copy.setOptionOrder(List.of());
        var pages = columns(assembly.assemble(paper, copy, 0, 0));
        assertEquals(numbers(1, 4), pages.get(0).get(0));
        assertEquals(List.of("05"), pages.get(0).get(1));
        assertEquals(numbers(6, 8), pages.get(1).get(0));
        assertEquals(List.of(), pages.get(1).get(1));
    }

    @Test
    void asPerExcel_aPageThatCannotHoldItsQuestionsIsRefused() throws IOException {
        byte[] paper = withRowHeights(twoColumnPaper(16, 8), 140);
        JumblingRunCopy copy = new JumblingRunCopy();
        copy.setCopyIndex(1);
        copy.setPageOrder(List.of(1, 2));
        copy.setQuestionOrder(numbers(1, 16));
        copy.setPageSizes(List.of(10, 6));
        copy.setOptionOrder(List.of());
        IllegalStateException ex = assertThrows(IllegalStateException.class, () -> assembly.assemble(paper, copy, 0, 0));
        assertTrue(ex.getMessage().contains("two columns"), ex.getMessage());
    }

    @Test
    void export_equalColumnCountsExceedingPairedCapacityStayUnpairedWithoutOverflow() throws IOException {
        // Left: [240, 240, 175] = 655 <= 671.81; Right: [175, 155, 220] = 550 <= 671.81
        // Paired sum: 240 + 240 + 220 = 700 > 671.81 -> must stay unpaired with default MinimumHeight=32.
        List<Double> heights = List.of(240.0, 240.0, 175.0, 175.0, 155.0, 220.0);
        byte[] paper = generator.generate(questions(6), IdmlTemplateGenerator.Language.SINGLE,
                IdmlTemplateGenerator.RowFormat.ONE_ROW, IdmlTemplateGenerator.Columns.TWO_COLUMN,
                List.of(6), 0, "txn-unpaired", "Sample.pdf", null, 12, heights);
        Map<String, byte[]> files = unzip(paper);
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            if (!e.getKey().startsWith("Stories/Story_qst")) {
                continue;
            }
            String xml = new String(e.getValue(), StandardCharsets.UTF_8);
            Matcher mh = Pattern.compile("MinimumHeight=\"([0-9.]+)\"").matcher(xml);
            double sumMin = 0;
            while (mh.find()) {
                sumMin += Double.parseDouble(mh.group(1));
            }
            assertTrue(sumMin <= IdmlPagePlanner.CAPACITY, "table MinimumHeight sum must not overflow page: " + sumMin);
            Matcher optBlock = Pattern.compile("<ParagraphStyleRange AppliedParagraphStyle=\"ParagraphStyle/English\"[^>]*>(.*?)</ParagraphStyleRange>", Pattern.DOTALL).matcher(xml);
            while (optBlock.find()) {
                assertFalse(optBlock.group(1).contains("PointSize=\"3\""), "options must not end with trailing 3pt Br");
            }
        }
    }

    @Test
    void export_wideQuestionLabelsAlignTabStopsWithoutHyphenationOrJustification() throws IOException {
        List<IdmlTemplateGenerator.Question> prefixed = List.of(
                new IdmlTemplateGenerator.Question("Q-61", "Which elementary particle mediates the strong nuclear force?",
                        List.of("Photon", "W boson", "Gluon", "Graviton"), null, null, false),
                new IdmlTemplateGenerator.Question("Q-100", "What is the mass energy equivalence formula?",
                        List.of("E = mc^2", "E = m^2c", "E = 1/2 mc^2", "E = mc"), null, null, false)
        );
        byte[] paper = generator.generate(prefixed, IdmlTemplateGenerator.Language.SINGLE,
                IdmlTemplateGenerator.RowFormat.ONE_ROW, IdmlTemplateGenerator.Columns.TWO_COLUMN,
                List.of(2), 0, "txn-prefixed", "Prefixed.pdf", null, 12, List.of(120.0, 120.0));
        Map<String, byte[]> files = unzip(paper);
        String stylesXml = new String(files.get("Resources/Styles.xml"), StandardCharsets.UTF_8);

        Matcher numberStyle = Pattern.compile("<ParagraphStyle Self=\"ParagraphStyle/number\"([^>]*)>(.*?)</ParagraphStyle>", Pattern.DOTALL).matcher(stylesXml);
        assertTrue(numberStyle.find(), "ParagraphStyle/number missing");
        assertTrue(numberStyle.group(1).contains("LeftIndent=\"38\""), numberStyle.group(1));
        assertTrue(numberStyle.group(1).contains("FirstLineIndent=\"-38\""), numberStyle.group(1));
        assertTrue(numberStyle.group(1).contains("Justification=\"LeftAlign\""), numberStyle.group(1));
        assertTrue(numberStyle.group(1).contains("Hyphenation=\"false\""), numberStyle.group(1));
        assertFalse(numberStyle.group(2).contains("<Position type=\"unit\">27</Position>"), "stale 27pt tab stop");
        assertFalse(numberStyle.group(2).contains("<Position type=\"unit\">54</Position>"), "stale 54pt fallback stop");
        assertTrue(numberStyle.group(2).contains("<Position type=\"unit\">38</Position>"), numberStyle.group(2));

        Matcher englishStyle = Pattern.compile("<ParagraphStyle Self=\"ParagraphStyle/English\"([^>]*)>(.*?)</ParagraphStyle>", Pattern.DOTALL).matcher(stylesXml);
        assertTrue(englishStyle.find(), "ParagraphStyle/English missing");
        assertTrue(englishStyle.group(1).contains("LeftIndent=\"58\""), englishStyle.group(1));
        assertTrue(englishStyle.group(1).contains("FirstLineIndent=\"-20\""), englishStyle.group(1));
        assertTrue(englishStyle.group(1).contains("Justification=\"LeftAlign\""), englishStyle.group(1));
        assertTrue(englishStyle.group(1).contains("Hyphenation=\"false\""), englishStyle.group(1));
        assertTrue(englishStyle.group(2).contains("<Position type=\"unit\">58</Position>"), englishStyle.group(2));

        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            if (!e.getKey().startsWith("Stories/Story_qst")) {
                continue;
            }
            String xml = new String(e.getValue(), StandardCharsets.UTF_8);
            if (!xml.contains("ParagraphStyle/number")) {
                continue;
            }
            assertTrue(xml.contains("LeftIndent=\"38\" FirstLineIndent=\"-38\""), xml);
            assertTrue(xml.contains("LeftIndent=\"58\" FirstLineIndent=\"-20\""), xml);
            assertTrue(xml.contains("Hyphenation=\"false\""), xml);
            assertTrue(xml.contains("Justification=\"LeftAlign\""), xml);
        }
    }
}
