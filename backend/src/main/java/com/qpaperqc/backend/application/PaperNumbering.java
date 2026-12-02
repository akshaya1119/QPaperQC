package com.qpaperqc.backend.application;

import com.qpaperqc.backend.application.extraction.ExtractionConsistencyCheck;
import com.qpaperqc.backend.application.extraction.QuestionRow;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * Paper QC's numbering check for an ordinary paper — one language, or translated pairs (no
 * sections, no alternative language sections; those keep {@link ExtractionConsistencyCheck}).
 * <ul>
 *   <li>The paper is read as question <b>slots</b> — on a bilingual paper a question's English and
 *       Hindi copies side by side, else one row each. A slot whose copies agree on a number that is
 *       in sequence with the agreeing slots around it is trusted.</li>
 *   <li>The slots between two trusted ones are numbered by counting (between Q7 and Q10 there are two
 *       slots: 8 and 9) — so a misread number (३५ for 34, ५०० for 40, "ब" or "CO5" for a number) is
 *       reported with the number it should be, even when both copies are misread.</li>
 *   <li><b>Gaps</b> are found per language — a Hindi copy missing beside its English one shows — with
 *       a misread number counted at its corrected number, so a question that is there but misnumbered
 *       is never offered to be added again.</li>
 * </ul>
 */
public final class PaperNumbering {

    /** A question whose number looks misread; {@code suggested} is null when it can't be told. */
    public record Misread(int index, String language, String current, String suggested, String note) {
    }

    public record Result(List<ExtractionConsistencyCheck.Gap> gaps, int missingCount, List<Misread> misreads) {
    }

    private PaperNumbering() {
    }

    /**
     * Whether this check applies: not sectioned, no alternative language sections, and no language
     * that starts again from Q1, Q2 (a sectioned paper received before the Sectioned flag) — a lone
     * stray "1" (e.g. Q11 misread) is not a restart.
     */
    public static boolean applies(List<QuestionRow> rows, boolean sectioned) {
        if (sectioned || rows.stream().anyMatch(r -> QuestionRow.SINGLE.equals(r.layout()))) {
            return false;
        }
        Map<String, Integer> starts = new LinkedHashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            if (!"1".equals(ExtractionConsistencyCheck.numberKey(rows.get(i).questionNumber()))) {
                continue;
            }
            String language = languageOf(rows.get(i));
            for (int j = i + 1; j < rows.size(); j++) {
                if (languageOf(rows.get(j)).equals(language)) {
                    if ("2".equals(ExtractionConsistencyCheck.numberKey(rows.get(j).questionNumber()))) {
                        starts.merge(language, 1, Integer::sum);
                    }
                    break;
                }
            }
        }
        return starts.values().stream().noneMatch(count -> count > 1);
    }

    /** {@code expectedCount} — the paper's number of questions, when a Paper Config is known. */
    public static Result analyse(List<QuestionRow> rows, boolean bilingual, Integer expectedCount) {
        int size = rows.size();
        Integer[] numbers = new Integer[size];
        String[] groups = new String[size];
        for (int i = 0; i < size; i++) {
            String key = ExtractionConsistencyCheck.numberKey(rows.get(i).questionNumber());
            numbers[i] = key.matches("\\d{1,6}") ? Integer.valueOf(key) : null;
            groups[i] = bilingual ? languageOf(rows.get(i)) : "";
        }

        // Slots: a question's copies side by side (English + Hindi), or one row on a one-language paper.
        List<int[]> slots = slots(groups, numbers, bilingual);
        Integer[] agreed = new Integer[slots.size()];
        for (int s = 0; s < slots.size(); s++) {
            Integer n = null;
            boolean same = true;
            for (int i : slots.get(s)) {
                if (numbers[i] == null || (n != null && !n.equals(numbers[i]))) {
                    same = false;
                }
                n = n == null ? numbers[i] : n;
            }
            agreed[s] = same && n != null && (expectedCount == null || expectedCount <= 0 || (n >= 1 && n <= expectedCount)) ? n : null;
        }
        // Trusted: the longest run of agreed slots already in increasing order — the questions in their
        // right place; everything else is misnumbered or out of order.
        boolean[] trusted = longestIncreasing(agreed);

        // Each run of untrusted slots between two trusted ones is numbered by counting, when it fits.
        Integer[] assigned = new Integer[slots.size()];
        int pos = 0;
        while (pos < slots.size()) {
            if (trusted[pos]) {
                assigned[pos] = agreed[pos];
                pos++;
                continue;
            }
            int runStart = pos;
            while (pos < slots.size() && !trusted[pos]) {
                pos++;
            }
            int count = pos - runStart;
            Integer before = runStart > 0 ? assigned[runStart - 1] : null;
            Integer after = pos < slots.size() ? agreed[pos] : null;
            Integer first = null;
            if (before != null && after != null) {
                first = after - before - 1 == count ? before + 1 : null;
            } else if (before == null && after != null) {
                first = after - count == 1 ? 1 : null; // the run starts the paper
            } else if (before != null) {
                first = expectedCount == null || before + count <= expectedCount ? before + 1 : null;
            }
            for (int k = 0; k < count; k++) {
                assigned[runStart + k] = first == null ? null : first + k;
            }
        }

        List<Misread> misreads = new ArrayList<>();
        Integer[] covered = new Integer[size]; // the number each row counts as, for the gap check
        for (int t = 0; t < slots.size(); t++) {
            int[] slot = slots.get(t);
            for (int i : slot) {
                Integer target = assigned[t];
                if (target != null) {
                    covered[i] = target;
                    if (!target.equals(numbers[i])) {
                        misreads.add(new Misread(i, rows.get(i).language(), rows.get(i).questionNumber(),
                                String.valueOf(target), "probably Q" + target + " — " + reason(rows, numbers, groups, slot, i, target) + "."));
                    }
                } else if (!trusted[t] && agreed[t] != null) {
                    // A sound number in the wrong place (e.g. Q35–36 read before Q31): out of order.
                    covered[i] = agreed[t];
                    misreads.add(new Misread(i, rows.get(i).language(), rows.get(i).questionNumber(),
                            String.valueOf(agreed[t]), "out of order — move it into place."));
                } else if (!trusted[t]) {
                    covered[i] = null;
                    misreads.add(new Misread(i, rows.get(i).language(), rows.get(i).questionNumber(), null,
                            "out of sequence — check this number" + (slot.length > 1 ? " and its translation's" : "") + "."));
                }
            }
        }
        misreads.sort(java.util.Comparator.comparingInt(Misread::index));

        // Gaps per language, from the numbers each row counts as.
        Map<String, TreeSet<Integer>> present = new LinkedHashMap<>();
        for (int i = 0; i < size; i++) {
            if (covered[i] != null) {
                present.computeIfAbsent(groups[i], k -> new TreeSet<>()).add(covered[i]);
            }
        }
        int overallMax = present.values().stream().filter(s -> !s.isEmpty()).mapToInt(TreeSet::last).max().orElse(0);
        int overallMin = present.values().stream().filter(s -> !s.isEmpty()).mapToInt(TreeSet::first).min().orElse(1);
        Map<Integer, List<String>> missingIn = new java.util.TreeMap<>();
        for (Map.Entry<String, TreeSet<Integer>> group : present.entrySet()) {
            for (int n = overallMin; n <= overallMax; n++) {
                if (!group.getValue().contains(n)) {
                    missingIn.computeIfAbsent(n, k -> new ArrayList<>()).add(group.getKey());
                }
            }
        }
        List<ExtractionConsistencyCheck.Gap> gaps = new ArrayList<>();
        int missingCount = 0;
        Integer runFrom = null;
        Integer runTo = null;
        String runLanguage = null;
        for (Map.Entry<Integer, List<String>> entry : missingIn.entrySet()) {
            int n = entry.getKey();
            // Missing in every language → the whole question (null); else just that language's copy.
            String language = entry.getValue().size() == present.size() ? null : entry.getValue().get(0);
            missingCount += entry.getValue().size() == present.size() ? 1 : entry.getValue().size();
            if (runFrom != null && n == runTo + 1 && java.util.Objects.equals(language, runLanguage)) {
                runTo = n;
                continue;
            }
            if (runFrom != null) {
                gaps.add(gap(rows, covered, groups, runFrom, runTo, runLanguage, bilingual));
            }
            runFrom = n;
            runTo = n;
            runLanguage = language;
        }
        if (runFrom != null) {
            gaps.add(gap(rows, covered, groups, runFrom, runTo, runLanguage, bilingual));
        }
        gaps.sort(java.util.Comparator.comparingInt(ExtractionConsistencyCheck.Gap::anchorIndex)
                .thenComparing(g -> !g.before()));
        return new Result(gaps, missingCount, misreads);
    }

    /** The missing numbers go after the last row numbered just below them (in that language, or
     * either language for a whole missing question) — else before the first row above them. */
    private static ExtractionConsistencyCheck.Gap gap(List<QuestionRow> rows, Integer[] covered, String[] groups,
                                                      int from, int to, String language, boolean bilingual) {
        String group = language == null ? null : language;
        int anchor = -1;
        boolean before = false;
        for (int i = 0; i < rows.size(); i++) {
            if (covered[i] != null && covered[i] < from && (group == null || group.equals(groups[i]))
                    && (anchor < 0 || covered[i] >= covered[anchor])) {
                anchor = i;
            }
        }
        if (anchor < 0) {
            for (int i = 0; i < rows.size(); i++) {
                if (covered[i] != null && covered[i] > to && (group == null || group.equals(groups[i]))) {
                    anchor = i;
                    before = true;
                    break;
                }
            }
        }
        if (anchor < 0) {
            anchor = 0;
            before = true;
        }
        QuestionRow row = rows.get(anchor);
        String gapLanguage = bilingual && language != null ? row.language() : null;
        return new ExtractionConsistencyCheck.Gap(from, to, anchor, before, gapLanguage, row.layout());
    }

    /** Marks the longest strictly increasing subsequence of the non-null values (ties: earliest). */
    private static boolean[] longestIncreasing(Integer[] values) {
        int n = values.length;
        int[] length = new int[n];
        int[] previous = new int[n];
        int best = -1;
        for (int i = 0; i < n; i++) {
            previous[i] = -1;
            if (values[i] == null) {
                continue;
            }
            length[i] = 1;
            for (int j = 0; j < i; j++) {
                if (values[j] != null && values[j] < values[i] && length[j] + 1 > length[i]) {
                    length[i] = length[j] + 1;
                    previous[i] = j;
                }
            }
            if (best < 0 || length[i] > length[best]) {
                best = i;
            }
        }
        boolean[] marked = new boolean[n];
        for (int i = best; i >= 0; i = previous[i]) {
            marked[i] = true;
        }
        return marked;
    }

    /**
     * The paper's question slots in order. On a bilingual paper the copies of a question sit side by
     * side, normally in the same language order — a row followed by the other language's row is one
     * slot (also the other way round when both carry the same number); a row whose translation is
     * absent is a slot of its own.
     */
    private static List<int[]> slots(String[] groups, Integer[] numbers, boolean bilingual) {
        List<int[]> slots = new ArrayList<>();
        String firstLanguage = bilingual ? firstLanguage(groups) : null;
        int i = 0;
        while (i < groups.length) {
            boolean pair = bilingual && i + 1 < groups.length && !groups[i + 1].equals(groups[i])
                    && (groups[i].equals(firstLanguage) || (numbers[i] != null && numbers[i].equals(numbers[i + 1])));
            if (pair) {
                slots.add(new int[] {i, i + 1});
                i += 2;
            } else {
                slots.add(new int[] {i});
                i++;
            }
        }
        return slots;
    }

    /** The language each pair starts with — the one that most often comes first in a row pair. */
    private static String firstLanguage(String[] groups) {
        Map<String, Integer> leads = new LinkedHashMap<>();
        for (int i = 0; i + 1 < groups.length; i += 2) {
            if (!groups[i].equals(groups[i + 1])) {
                leads.merge(groups[i], 1, Integer::sum);
            }
        }
        return leads.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey)
                .orElse(groups.length > 0 ? groups[0] : "");
    }

    private static String reason(List<QuestionRow> rows, Integer[] numbers, String[] groups, int[] slot, int i, int target) {
        for (int j : slot) {
            if (j != i && numbers[j] != null && numbers[j] == target) {
                return "its " + title(groups[j]) + " copy is Q" + target;
            }
        }
        return numbers[i] == null ? "not a number" : "it sits between Q" + (target - 1) + " and Q" + (target + 1);
    }

    private static String languageOf(QuestionRow row) {
        return row.language() == null ? "" : row.language().trim().toUpperCase(Locale.ROOT);
    }

    private static String title(String language) {
        return language == null || language.isEmpty() ? "other"
                : language.charAt(0) + language.substring(1).toLowerCase(Locale.ROOT);
    }
}
