package com.qpaperqc.backend.application.idml;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The question number at the start of a stem — written by {@link IdmlTemplateGenerator} as one run,
 * {@code "{qnum}.\t{text}"}. A typesetter's formatting can split it: the number in one run and the
 * tab starting the next ({@code <Content>27.</Content><Content> \tText…</Content>}). Both shapes are
 * read here, within one line (a {@code <Br />} starts afresh). A number split across runs must
 * contain a digit, so option text ("(A)", "& (B)") is never taken for one.
 */
final class IdmlStemNumber {

    private static final Pattern CONTENT = Pattern.compile("<Content>([^<]*)</Content>");
    private static final Pattern LINE_BREAK = Pattern.compile("<Br\\s*/>");
    private static final Pattern OPTION_LABEL = Pattern.compile("\\([A-Za-z]\\)");
    private static final Pattern DIGIT = Pattern.compile("\\p{Nd}");
    private static final int MAX_NUMBER_LENGTH = 20;

    /** Where the number is: the runs before the tab's run (text spans), the tab's run, and the number. */
    private record Hit(List<int[]> leadingRuns, int tabRunStart, int tabRunEnd, int tabIndex, String number) {
    }

    private IdmlStemNumber() {
    }

    /** The stem's question number (trailing full stop removed), or null if the fragment has none. */
    static String find(String xml) {
        Hit hit = locate(xml);
        return hit == null ? null : hit.number();
    }

    /** The fragment with its stem number replaced by {@code newNumber} (written "{newNumber}."). */
    static String replace(String xml, String newNumber) {
        Hit hit = locate(xml);
        if (hit == null) {
            return xml;
        }
        String tabRun = xml.substring(hit.tabRunStart(), hit.tabRunEnd());
        if (hit.leadingRuns().isEmpty()) {
            return xml.substring(0, hit.tabRunStart()) + newNumber + "." + tabRun.substring(hit.tabIndex())
                    + xml.substring(hit.tabRunEnd());
        }
        // Number split across runs: the first run holding part of it gets the new number, the rest
        // of the number's text is cleared, and the tab's run keeps its tab and the text after it.
        List<int[]> edits = new ArrayList<>(); // [start, end, index into texts]
        List<String> texts = new ArrayList<>();
        boolean placed = false;
        for (int[] run : hit.leadingRuns()) {
            String text = xml.substring(run[0], run[1]);
            String replacement = !placed && !text.isBlank() ? newNumber + "." : "";
            placed |= !replacement.isEmpty();
            edits.add(new int[] {run[0], run[1], texts.size()});
            texts.add(replacement);
        }
        edits.add(new int[] {hit.tabRunStart(), hit.tabRunEnd(), texts.size()});
        texts.add((placed ? "" : newNumber + ".") + tabRun.substring(hit.tabIndex()));

        StringBuilder out = new StringBuilder(xml);
        for (int i = edits.size() - 1; i >= 0; i--) {
            int[] edit = edits.get(i);
            out.replace(edit[0], edit[1], texts.get(edit[2]));
        }
        return out.toString();
    }

    private static Hit locate(String xml) {
        List<int[]> leading = new ArrayList<>();
        StringBuilder leadingText = new StringBuilder();
        int lastEnd = 0;
        Matcher m = CONTENT.matcher(xml);
        while (m.find()) {
            if (LINE_BREAK.matcher(xml).region(lastEnd, m.start()).find()) {
                leading.clear();
                leadingText.setLength(0);
            }
            lastEnd = m.end();
            String text = m.group(1);
            int tab = text.indexOf('\t');
            if (tab < 0) {
                leading.add(new int[] {m.start(1), m.end(1)});
                leadingText.append(text);
                if (leadingText.length() > MAX_NUMBER_LENGTH) {
                    leading.clear();
                    leadingText.setLength(0);
                }
                continue;
            }
            boolean split = !leadingText.toString().isBlank();
            String candidate = split ? (leadingText + text.substring(0, tab)).strip() : text.substring(0, tab);
            if (OPTION_LABEL.matcher(candidate.strip()).matches()) {
                leading.clear();
                leadingText.setLength(0);
                continue;
            }
            if (candidate.endsWith(".")) {
                candidate = candidate.substring(0, candidate.length() - 1);
            }
            boolean usable = !candidate.isBlank()
                    && (!split || (candidate.length() <= MAX_NUMBER_LENGTH && DIGIT.matcher(candidate).find()));
            if (usable) {
                return new Hit(split ? List.copyOf(leading) : List.of(), m.start(1), m.end(1), tab, candidate);
            }
            leading.clear();
            leadingText.setLength(0);
        }
        return null;
    }
}
