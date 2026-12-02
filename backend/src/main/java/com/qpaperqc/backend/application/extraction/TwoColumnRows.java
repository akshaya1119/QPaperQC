package com.qpaperqc.backend.application.extraction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Lays a bilingual paper's questions out as rows of two side-by-side blocks, the way the Excel
 * export (and the on-screen table, which mirrors this in TypeScript) shows them:
 * <ul>
 *   <li>a translated pair (PAIRED) is one row: English copy left, Hindi copy right — unchanged from
 *       before mixed layouts existed;</li>
 *   <li>a single-language section (SINGLE) is laid out as printed: on each page, the left column's
 *       questions are matched in order with the right column's questions, so a row holds two
 *       different questions, each with its own number as printed (e.g. Q41 | Q45).</li>
 * </ul>
 * Question numbers are never assumed unique — alternative language sections reuse them — so rows
 * are built from position (the extraction order), not by looking numbers up.
 */
public final class TwoColumnRows {

    public record Row(QuestionRow left, QuestionRow right) {
    }

    private TwoColumnRows() {
    }

    /** True when the rows carry layout information (extracted after mixed-layout support). */
    public static boolean hasLayout(List<QuestionRow> rows) {
        return rows.stream().anyMatch(r -> r.layout() != null);
    }

    public static List<Row> build(List<QuestionRow> rows) {
        List<Row> result = new ArrayList<>();
        int i = 0;
        while (i < rows.size()) {
            boolean paired = !QuestionRow.SINGLE.equals(rows.get(i).layout());
            int end = i;
            while (end < rows.size() && paired == !QuestionRow.SINGLE.equals(rows.get(end).layout())) {
                end++;
            }
            List<QuestionRow> run = rows.subList(i, end);
            result.addAll(paired ? pairRows(run) : singleRows(run));
            i = end;
        }
        return result;
    }

    /** One row per question number within this run of translated pairs, English left. */
    private static List<Row> pairRows(List<QuestionRow> run) {
        Map<String, QuestionRow[]> byNumber = new LinkedHashMap<>();
        List<Row> extra = new ArrayList<>();
        for (QuestionRow row : run) {
            QuestionRow[] slots = byNumber.computeIfAbsent(ExtractionConsistencyCheck.numberKey(row.questionNumber()),
                    k -> new QuestionRow[2]);
            int side = "HINDI".equalsIgnoreCase(row.language()) ? 1 : 0;
            if (slots[side] == null) {
                slots[side] = row;
            } else if (slots[1 - side] == null) {
                slots[1 - side] = row;
            } else {
                extra.add(new Row(row, null)); // a third copy — never dropped, shown on its own row
            }
        }
        List<Row> rows = new ArrayList<>();
        byNumber.values().forEach(s -> rows.add(new Row(s[0], s[1])));
        rows.addAll(extra);
        return rows;
    }

    /** Page by page: the i-th left-column question beside the i-th right-column question. */
    private static List<Row> singleRows(List<QuestionRow> run) {
        List<Row> rows = new ArrayList<>();
        int i = 0;
        while (i < run.size()) {
            Integer page = run.get(i).pageNumber();
            int end = i;
            while (end < run.size() && Objects.equals(page, run.get(end).pageNumber())) {
                end++;
            }
            List<QuestionRow> onPage = run.subList(i, end);
            List<QuestionRow> left = new ArrayList<>();
            List<QuestionRow> right = new ArrayList<>();
            boolean columnsKnown = onPage.stream().allMatch(r -> r.column() != null);
            for (QuestionRow row : onPage) {
                if (columnsKnown && QuestionRow.RIGHT.equals(row.column())) {
                    right.add(row);
                } else {
                    left.add(row); // column unknown: keep printed order, one question per row
                }
            }
            for (int k = 0; k < Math.max(left.size(), right.size()); k++) {
                rows.add(new Row(k < left.size() ? left.get(k) : null, k < right.size() ? right.get(k) : null));
            }
            i = end;
        }
        return rows;
    }
}
