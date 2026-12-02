package com.qpaperqc.backend.application.jumbling;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import com.qpaperqc.backend.application.idml.JumblingIdmlAssemblyService;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntUnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExcelJumblingServiceTest {

    private static JumblingContextResolver.Context ctx(int questions, int perPage, boolean lastMovable) {
        List<List<String>> slices = new ArrayList<>();
        for (int from = 1; from <= questions; from += perPage) {
            List<String> page = new ArrayList<>();
            for (int q = from; q < from + perPage && q <= questions; q++) {
                page.add(String.valueOf(q));
            }
            slices.add(page);
        }
        return new JumblingContextResolver.Context(perPage, slices.size(), slices, Map.of(), 1, Set.of(), lastMovable, "note");
    }

    private static byte[] sheet(int n, IntUnaryOperator setB, IntUnaryOperator setC, IntUnaryOperator setD) throws Exception {
        try (XSSFWorkbook wb = new XSSFWorkbook()) {
            Sheet s = wb.createSheet();
            Row title = s.createRow(0);
            title.createCell(0).setCellValue("Answer key");
            Row h = s.createRow(1);
            String[] heads = {"Question Number", "Set A", "Set B", "Set C", "Set D"};
            for (int i = 0; i < heads.length; i++) h.createCell(i).setCellValue(heads[i]);
            for (int q = 1; q <= n; q++) {
                Row r = s.createRow(q + 1);
                r.createCell(0).setCellValue(q);
                r.createCell(1).setCellValue(q);
                r.createCell(2).setCellValue(setB.applyAsInt(q));
                r.createCell(3).setCellValue(setC.applyAsInt(q));
                r.createCell(4).setCellValue(setD.applyAsInt(q));
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            wb.write(out);
            return out.toByteArray();
        }
    }

    // The sample chart: B swaps halves, C reverses all, D reverses each half.
    private static final IntUnaryOperator B = q -> q <= 50 ? q + 50 : q - 50;
    private static final IntUnaryOperator C = q -> 101 - q;
    private static final IntUnaryOperator D = q -> q <= 50 ? 51 - q : 151 - q;

    @Test
    void sampleChartIsReadAsNewNumbers() throws Exception {
        var c = ctx(100, 5, true);
        var sets = ExcelJumblingService.parseSheet(sheet(100, B, C, D), c);
        assertEquals(4, sets.size());
        List<String> master = c.questionSlices().stream().flatMap(List::stream).toList();

        // Set B: position 1 holds the question whose new number is 1, i.e. original Q51.
        var b = ExcelJumblingService.newOrder(sets.get(1), master);
        assertEquals("51", b.get(0));
        assertEquals("1", b.get(50));
        assertEquals("100", ExcelJumblingService.newOrder(sets.get(2), master).get(0));
        assertEquals("50", ExcelJumblingService.newOrder(sets.get(3), master).get(0));
        assertEquals(master, ExcelJumblingService.newOrder(sets.get(0), master)); // Set A = identity
    }

    private static JumblingIdmlAssemblyService.Measure measure(int questions, double each, double capacity, double gap) {
        Map<String, Double> heights = new java.util.LinkedHashMap<>();
        for (int q = 1; q <= questions; q++) {
            heights.put(String.valueOf(q), each);
        }
        return new JumblingIdmlAssemblyService.Measure(heights, capacity, gap, false);
    }

    @Test
    void alwaysExactlyTheOriginalNumberOfPagesEvenlyFilled() {
        // 10 equal questions on 5 pages: 2 on each — not 3,3,3,1 with an empty fifth page.
        List<String> order = List.of("1", "2", "3", "4", "5", "6", "7", "8", "9", "10");
        List<String> errors = new ArrayList<>();
        assertEquals(List.of(2, 2, 2, 2, 2), ExcelJumblingService.planPages("B", order, measure(10, 100, 330, 10), 5, errors).sizes());
        assertTrue(errors.isEmpty());
    }

    @Test
    void longQuestionsGetFewerPerPageShortOnesMore() {
        Map<String, Double> heights = new java.util.LinkedHashMap<>();
        heights.put("1", 300.0);
        heights.put("2", 300.0);
        heights.put("3", 50.0);
        heights.put("4", 50.0);
        heights.put("5", 50.0);
        heights.put("6", 50.0);
        heights.put("7", 50.0);
        heights.put("8", 50.0);
        var m = new JumblingIdmlAssemblyService.Measure(heights, 400, 0, false);
        List<String> errors = new ArrayList<>();
        List<Integer> sizes = ExcelJumblingService.planPages("B", List.of("1", "2", "3", "4", "5", "6", "7", "8"), m, 3, errors).sizes();
        assertTrue(errors.isEmpty(), errors.toString());
        assertEquals(3, sizes.size());
        assertEquals(8, sizes.stream().mapToInt(Integer::intValue).sum());
        assertTrue(sizes.stream().allMatch(x -> x >= 1), sizes.toString());
        assertTrue(sizes.get(2) > sizes.get(0), "the page of short questions holds more: " + sizes);
    }

    @Test
    void notFittingOnTheOriginalPagesIsRefusedWithTheMissingRoom() {
        List<String> order = List.of("1", "2", "3", "4", "5", "6");
        List<String> errors = new ArrayList<>();
        // 6 questions of 100pt on 3 pages of 150pt: each page would need 200pt.
        assertEquals(List.of(), ExcelJumblingService.planPages("B", order, measure(6, 100, 150, 0), 3, errors).sizes());
        assertEquals(1, errors.size());
        assertTrue(errors.get(0).contains("don't fit on 3 pages") && errors.get(0).contains("34% more room"), errors.get(0));
        errors.clear();
        ExcelJumblingService.planPages("C", order, measure(6, 100, 1000, 0), 9, errors);
        assertTrue(errors.get(0).contains("can't fill 9 pages"), errors.get(0));
    }

    /** Bilingual questions of one 100pt row each, with 6pt padding above and below the text. */
    private static JumblingIdmlAssemblyService.Measure bilingual(int questions, double capacity) {
        Map<String, Double> heights = new java.util.LinkedHashMap<>();
        Map<String, List<JumblingIdmlAssemblyService.RowMetric>> rows = new java.util.LinkedHashMap<>();
        for (int q = 1; q <= questions; q++) {
            heights.put(String.valueOf(q), 100.0);
            rows.put(String.valueOf(q), List.of(new JumblingIdmlAssemblyService.RowMetric(100, 6, 6, 32)));
        }
        return new JumblingIdmlAssemblyService.Measure(heights, capacity, 0, false, rows);
    }

    @Test
    void aSetThatFitsKeepsItsSpacing() {
        List<String> errors = new ArrayList<>();
        var plan = ExcelJumblingService.planPages("B", List.of("1", "2", "3", "4"), bilingual(4, 200), 2, errors);
        assertEquals(List.of(2, 2), plan.sizes());
        assertEquals(null, plan.tightSpacing());
    }

    @Test
    void aSetThatNeedsAPageMoreIsTightenedOnlyAsMuchAsNeeded() {
        // 6 questions of 100pt on 2 pages of 291pt: 3 per page need 300pt. Padding 6 -> p saves 2*(6-p) per
        // question, so 3*(100 - 2*(6-p)) <= 291 needs p <= 4.5.
        List<String> errors = new ArrayList<>();
        var plan = ExcelJumblingService.planPages("B", List.of("1", "2", "3", "4", "5", "6"), bilingual(6, 291), 2, errors);
        assertTrue(errors.isEmpty(), errors.toString());
        assertEquals(List.of(3, 3), plan.sizes());
        assertEquals(4.5, plan.tightSpacing(), 0.001);
    }

    @Test
    void neverTighterThanThreePoints() {
        // 3 per page at 3pt padding = 3*94 = 282pt; a 281pt page can't take them.
        List<String> errors = new ArrayList<>();
        var plan = ExcelJumblingService.planPages("B", List.of("1", "2", "3", "4", "5", "6"), bilingual(6, 281), 2, errors);
        assertEquals(List.of(), plan.sizes());
        assertTrue(errors.get(0).contains("reduced to 3 pt"), errors.get(0));
    }

    @Test
    void singleLanguageTightensTheGapBetweenBoxes() {
        // 3 boxes of 90pt + 2 gaps on a 280pt page: gap 10 needs 290; gap 5 needs 280.
        List<String> errors = new ArrayList<>();
        var plan = ExcelJumblingService.planPages("B", List.of("1", "2", "3", "4", "5", "6"), measure(6, 90, 280, 10), 2, errors);
        assertTrue(errors.isEmpty(), errors.toString());
        assertEquals(List.of(3, 3), plan.sizes());
        assertTrue(plan.tightSpacing() >= 4.75 && plan.tightSpacing() <= 5.0, "largest quarter-point gap that fits: " + plan.tightSpacing());
    }

    @Test
    void onlyQuestionsOnPageOneGetTheOptionOrderPinnedOnesStay() {
        Map<String, List<String>> labels = new java.util.LinkedHashMap<>();
        for (String q : List.of("1", "2", "3", "4", "5")) {
            labels.put(q, List.of("A", "B", "C", "D"));
        }
        labels.put("2", List.of("A", "B", "C")); // three options only
        var c = new JumblingContextResolver.Context(5, 2, List.of(List.of("1", "2", "3"), List.of("4", "5")), labels, 1,
                Set.of("3"), true, null);
        java.util.Set<String> kept = new java.util.LinkedHashSet<>();
        // Page 1 of this set holds 5, 2, 3; page 2 holds 4, 1.
        var orders = ExcelJumblingService.firstPageOptionOrders(List.of("5", "2", "3", "4", "1"), 3,
                List.of("B", "C", "A", "D"), c, kept);
        assertEquals(List.of("B", "C", "A", "D"), orders.get("5"));
        assertEquals(List.of("B", "C", "A"), orders.get("2"), "only the letters the question has");
        assertEquals(List.of("A", "B", "C", "D"), orders.get("3"), "pinned option: kept as it is");
        assertEquals(List.of("A", "B", "C", "D"), orders.get("4"), "page 2: untouched");
        assertEquals(List.of("A", "B", "C", "D"), orders.get("1"));
        assertEquals(Set.of("3"), kept);
    }

    @Test
    void optionOrderIsChainedSetAfterSet() {
        var orders = PageReorderAlgorithm.generateOrders(List.of("B", "C"), List.of("A", "B", "C", "D"), 3, "option", "x");
        assertEquals(List.of("B", "C", "A", "D"), orders.get(0)); // Set B
        assertEquals(List.of("C", "A", "B", "D"), orders.get(1)); // Set C = the rule applied again to Set B
    }

    @Test
    void duplicateOrMissingNumbersAreRefused() throws Exception {
        var c = ctx(100, 5, true);
        var ex = assertThrows(IllegalArgumentException.class,
                () -> ExcelJumblingService.parseSheet(sheet(100, q -> q == 3 ? 4 : B.applyAsInt(q), C, D), c));
        assertTrue(ex.getMessage().contains("used twice"));
        var ex2 = assertThrows(IllegalArgumentException.class,
                () -> ExcelJumblingService.parseSheet(sheet(90, B, C, D), c));
        assertTrue(ex2.getMessage().contains("missing from the sheet"));
    }
}
