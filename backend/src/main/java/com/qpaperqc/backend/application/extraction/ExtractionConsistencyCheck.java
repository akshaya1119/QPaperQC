package com.qpaperqc.backend.application.extraction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.regex.Matcher;

/**
 * Deterministic checks run on every extraction before it is saved — no AI involved — so structural
 * mistakes are surfaced for a person to review instead of being silently stored:
 * <ul>
 *   <li>gaps in the question numbering (a question was missed);</li>
 *   <li>on a monolingual paper, the same question number extracted more than once;</li>
 *   <li>on a bilingual paper: a translated pair whose two copies don't carry one ENGLISH and one
 *       HINDI tag, or a "pair" with only one copy found. Single-language questions are deliberately
 *       NOT checked for unique numbers — alternative language sections reuse them (user's rule).</li>
 * </ul>
 */
public final class ExtractionConsistencyCheck {

    private static final int MAX_NOTES = 25;

    private ExtractionConsistencyCheck() {
    }

    /**
     * Questions that look missing, with the page range they should be printed on — used both for
     * the review notes and to decide which extraction batches to re-run automatically.
     */
    public record MissingQuestions(String note, int count, int pageFrom, int pageTo) {
    }

    public static List<MissingQuestions> findMissing(List<QuestionRow> rows, boolean bilingual) {
        boolean hasAlternativeSections = bilingual && rows.stream().anyMatch(r -> QuestionRow.SINGLE.equals(r.layout()));
        return hasAlternativeSections ? checkSections(rows) : paperGaps(rows);
    }

    /**
     * Where a run of missing question numbers belongs in the paper — for Paper QC, which shows a
     * "not found" marker there and lets a person type the questions in. {@code anchorIndex} is the
     * row (in {@code rows}) the missing questions go {@code before} or after; {@code language} and
     * {@code layout} describe the section they are missing from (language null for translated pairs).
     */
    public record Gap(int fromNumber, int toNumber, int anchorIndex, boolean before, String language, String layout) {
    }

    public static List<Gap> findGaps(List<QuestionRow> rows, boolean bilingual) {
        boolean hasAlternativeSections = bilingual && rows.stream().anyMatch(r -> QuestionRow.SINGLE.equals(r.layout()));
        List<int[]> sections = new ArrayList<>(); // [start, end) row indexes
        if (hasAlternativeSections) {
            int i = 0;
            while (i < rows.size()) {
                boolean paired = !QuestionRow.SINGLE.equals(rows.get(i).layout());
                String language = rows.get(i).language();
                int end = i;
                while (end < rows.size()) {
                    QuestionRow r = rows.get(end);
                    boolean rPaired = !QuestionRow.SINGLE.equals(r.layout());
                    if (rPaired != paired || (!paired && !Objects.equals(language, r.language()))) {
                        break;
                    }
                    end++;
                }
                sections.add(new int[] {i, end});
                i = end;
            }
        } else if (!rows.isEmpty()) {
            sections.add(new int[] {0, rows.size()});
        }

        // Per section: each number's first and last row, in number order.
        List<java.util.TreeMap<Integer, int[]>> numbered = new ArrayList<>();
        for (int[] section : sections) {
            java.util.TreeMap<Integer, int[]> byNumber = new java.util.TreeMap<>();
            for (int k = section[0]; k < section[1]; k++) {
                String key = numberKey(rows.get(k).questionNumber());
                if (key.matches("\\d+")) {
                    int index = k;
                    byNumber.merge(Integer.parseInt(key), new int[] {k, k}, (a, b) -> new int[] {a[0], index});
                }
            }
            numbered.add(byNumber);
        }

        List<Gap> gaps = new ArrayList<>();
        Integer blockEnd = null;
        int blockLastRow = -1;
        int blockFrom = Integer.MAX_VALUE;
        int blockTo = Integer.MIN_VALUE;
        List<Integer> blockSections = new ArrayList<>();
        for (int s = 0; s <= sections.size(); s++) {
            java.util.TreeMap<Integer, int[]> byNumber = s < sections.size() ? numbered.get(s) : null;
            if (byNumber != null && byNumber.isEmpty()) {
                continue;
            }
            // A section that restarts the numbering is an alternative of the current block.
            boolean newBlock = byNumber == null || blockSections.isEmpty() || byNumber.firstKey() > blockTo;
            if (newBlock && !blockSections.isEmpty()) {
                if (blockSections.size() > 1) {
                    for (int b : blockSections) {
                        java.util.TreeMap<Integer, int[]> alt = numbered.get(b);
                        if (alt.firstKey() > blockFrom) {
                            gaps.add(gap(rows, blockFrom, alt.firstKey() - 1, alt.firstEntry().getValue()[0], true));
                        }
                        if (alt.lastKey() < blockTo) {
                            gaps.add(gap(rows, alt.lastKey() + 1, blockTo, alt.lastEntry().getValue()[1], false));
                        }
                    }
                }
                blockEnd = blockEnd == null ? blockTo : Math.max(blockEnd, blockTo);
                blockSections.clear();
            }
            if (byNumber == null) {
                break;
            }
            if (newBlock) {
                if (blockEnd != null && byNumber.firstKey() > blockEnd + 1) {
                    gaps.add(gap(rows, blockEnd + 1, byNumber.firstKey() - 1, blockLastRow, false));
                }
                blockFrom = byNumber.firstKey();
                blockTo = byNumber.lastKey();
            } else {
                blockFrom = Math.min(blockFrom, byNumber.firstKey());
                blockTo = Math.max(blockTo, byNumber.lastKey());
            }
            blockSections.add(s);
            blockLastRow = Math.max(blockLastRow, sections.get(s)[1] - 1);

            Integer previous = null;
            for (Map.Entry<Integer, int[]> entry : byNumber.entrySet()) {
                if (previous != null && entry.getKey() > previous + 1) {
                    gaps.add(gap(rows, previous + 1, entry.getKey() - 1, byNumber.get(previous)[1], false));
                }
                previous = entry.getKey();
            }
        }
        gaps.sort(java.util.Comparator.comparingInt(Gap::anchorIndex).thenComparing(g -> !g.before()));
        return gaps;
    }

    private static Gap gap(List<QuestionRow> rows, int from, int to, int anchorIndex, boolean before) {
        QuestionRow anchor = rows.get(anchorIndex);
        boolean paired = QuestionRow.PAIRED.equals(anchor.layout());
        return new Gap(from, to, anchorIndex, before, paired ? null : anchor.language(), anchor.layout());
    }

    public static int countMissing(List<MissingQuestions> missing) {
        return missing.stream().mapToInt(MissingQuestions::count).sum();
    }

    public static List<String> check(List<QuestionRow> rows, boolean bilingual) {
        List<String> notes = new ArrayList<>();
        Map<String, List<QuestionRow>> byNumber = new LinkedHashMap<>();
        for (QuestionRow row : rows) {
            byNumber.computeIfAbsent(numberKey(row.questionNumber()), k -> new ArrayList<>()).add(row);
        }

        if (!bilingual) {
            for (Map.Entry<String, List<QuestionRow>> entry : byNumber.entrySet()) {
                if (entry.getValue().size() > 1) {
                    notes.add("Q" + entry.getKey() + " was extracted " + entry.getValue().size()
                            + " times — check for a duplicate or a misread number.");
                }
            }
        } else {
            // Single-language questions are never checked for unique numbers: a paper may hold
            // alternative language sections (Hindi / English / Sanskrit / Urdu) that reuse the same
            // numbers, each typed exactly as printed. Only translated pairs are checked.
            Map<String, List<QuestionRow>> pairedByNumber = new LinkedHashMap<>();
            for (QuestionRow row : rows) {
                if (QuestionRow.PAIRED.equals(row.layout())) {
                    pairedByNumber.computeIfAbsent(numberKey(row.questionNumber()), k -> new ArrayList<>()).add(row);
                }
            }
            for (Map.Entry<String, List<QuestionRow>> entry : pairedByNumber.entrySet()) {
                String number = entry.getKey();
                List<QuestionRow> copies = entry.getValue();
                long english = copies.stream().filter(r -> "ENGLISH".equalsIgnoreCase(r.language())).count();
                long hindi = copies.stream().filter(r -> "HINDI".equalsIgnoreCase(r.language())).count();
                if (copies.size() == 1) {
                    notes.add("Q" + number + " is marked as a translated pair but only the "
                            + copies.get(0).language() + " copy was found.");
                } else if (copies.size() > 2) {
                    notes.add("Q" + number + " was extracted " + copies.size() + " times as a translated pair — "
                            + "check for a duplicate or a misread number.");
                } else if (english != 1 || hindi != 1) {
                    notes.add("Q" + number + " has two copies but they are not one English and one Hindi — check how it is printed.");
                }
            }
        }

        // The paper-wide gap check is blind on papers with alternative sections (Q31–46 missing
        // from the English section is hidden by the Hindi section's Q31–46), so those papers get
        // the section-aware check instead.
        notes.addAll(0, findMissing(rows, bilingual).stream().map(MissingQuestions::note).filter(Objects::nonNull).toList());
        if (notes.size() > MAX_NOTES) {
            int more = notes.size() - MAX_NOTES;
            notes = new ArrayList<>(notes.subList(0, MAX_NOTES));
            notes.add("… and " + more + " more.");
        }
        return notes;
    }

    /**
     * Backstop for underline capture: a question that talks about "the underlined word" but has no
     * underlining marked (<u>…</u>) can't be answered as transcribed — flag it for a person to check
     * against the page, rather than let an error check call it meaningless.
     */
    public static List<String> checkUnderlining(List<QuestionRow> rows) {
        List<String> notes = new ArrayList<>();
        for (QuestionRow row : rows) {
            if (!UnderlineMarkup.mentionsUnderlining(row.question())) {
                continue;
            }
            boolean marked = UnderlineMarkup.hasMarkup(row.question())
                    || (row.options() != null && row.options().stream().anyMatch(UnderlineMarkup::hasMarkup));
            if (!marked) {
                notes.add("Q" + row.questionNumber() + (row.language() == null ? "" : " (" + title(row.language()) + ")")
                        + " mentions an underlined word, but no underlining was captured — check it against the page"
                        + (row.pageNumber() == null ? "." : " (page " + row.pageNumber() + ")."));
            }
        }
        return notes;
    }

    /**
     * Fine maths notation the AI can lose or misplace — on a real paper it read the bars over
     * repeating decimals but placed them over the wrong digits even at full resolution — so every
     * question using bar notation, or whose options came out identical, is flagged for a person to
     * check against the page.
     */
    public static List<String> checkNotation(List<QuestionRow> rows) {
        List<String> notes = new ArrayList<>();
        for (QuestionRow row : rows) {
            String label = "Q" + row.questionNumber() + (row.language() == null ? "" : " (" + title(row.language()) + ")");
            String page = row.pageNumber() == null ? "" : " (page " + row.pageNumber() + ")";
            List<String> options = row.options() == null ? List.of() : row.options();
            boolean bars = (row.question() != null && row.question().contains("\\overline"))
                    || options.stream().anyMatch(o -> o != null && o.contains("\\overline"));
            long distinct = options.stream().map(o -> o == null ? "" : o.replaceAll("\\s+", "")).distinct().count();
            if (options.size() >= 2 && distinct == 1) {
                notes.add(label + ": all options came out identical — notation such as a bar over repeating digits"
                        + " may have been lost; check against the page" + page + ".");
            } else if (bars) {
                notes.add(label + " uses bar notation (e.g. repeating decimals) — check each bar against the page"
                        + page + "; the AI can place a bar over the wrong digits.");
            }
        }
        return notes;
    }

    /** A run of questions in paper order: translated pairs, or one language printed once. */
    private record Section(String label, int firstPage, int lastPage, int from, int to, List<Integer> missing) {
        String describe() {
            return label + " (page" + (firstPage == lastPage ? " " + firstPage : "s " + firstPage + "–" + lastPage) + ")";
        }
    }

    /**
     * Splits the paper (in printed order) into sections — a run of translated pairs, or a run of one
     * language printed once — and checks them:
     * <ul>
     *   <li>numbers inside a section run without gaps;</li>
     *   <li>sections that restart the numbering are alternatives of the section before them (e.g.
     *       Language I in Hindi or in English) and must cover the same question range;</li>
     *   <li>each block of alternatives carries on from where the previous block ended.</li>
     * </ul>
     */
    private static List<MissingQuestions> checkSections(List<QuestionRow> rows) {
        List<Section> sections = new ArrayList<>();
        int i = 0;
        while (i < rows.size()) {
            QuestionRow first = rows.get(i);
            boolean paired = !QuestionRow.SINGLE.equals(first.layout());
            String language = paired ? null : first.language();
            int end = i;
            while (end < rows.size()) {
                QuestionRow r = rows.get(end);
                boolean rPaired = !QuestionRow.SINGLE.equals(r.layout());
                if (rPaired != paired || (!paired && !Objects.equals(language, r.language()))) {
                    break;
                }
                end++;
            }
            TreeSet<Integer> numbers = new TreeSet<>();
            int firstPage = Integer.MAX_VALUE;
            int lastPage = Integer.MIN_VALUE;
            for (QuestionRow r : rows.subList(i, end)) {
                String key = numberKey(r.questionNumber());
                if (key.matches("\\d+")) {
                    numbers.add(Integer.parseInt(key));
                }
                if (r.pageNumber() != null) {
                    firstPage = Math.min(firstPage, r.pageNumber());
                    lastPage = Math.max(lastPage, r.pageNumber());
                }
            }
            if (!numbers.isEmpty()) {
                List<Integer> missing = new ArrayList<>();
                for (int n = numbers.first(); n <= numbers.last(); n++) {
                    if (!numbers.contains(n)) {
                        missing.add(n);
                    }
                }
                String label = paired ? "Translated-pair section" : title(language) + " section";
                sections.add(new Section(label, firstPage == Integer.MAX_VALUE ? 0 : firstPage,
                        lastPage == Integer.MIN_VALUE ? 0 : lastPage, numbers.first(), numbers.last(), missing));
            }
            i = end;
        }

        List<MissingQuestions> notes = new ArrayList<>();
        for (Section section : sections) {
            if (!section.missing().isEmpty()) {
                notes.add(new MissingQuestions(section.describe() + ": " + describeNumbers(section.missing()) + " not found.",
                        section.missing().size(), section.firstPage(), section.lastPage()));
            }
        }

        // Group sections into blocks of alternatives: a section that restarts the numbering (its
        // first number is not past the previous section's last) is an alternative of the block.
        List<List<Section>> blocks = new ArrayList<>();
        for (Section section : sections) {
            List<Section> current = blocks.isEmpty() ? null : blocks.get(blocks.size() - 1);
            if (current != null && section.from() <= current.get(current.size() - 1).to()) {
                current.add(section);
            } else {
                List<Section> block = new ArrayList<>();
                block.add(section);
                blocks.add(block);
            }
        }
        Integer previousEnd = null;
        int previousLastPage = 0;
        for (List<Section> block : blocks) {
            int from = block.stream().mapToInt(Section::from).min().orElse(0);
            int to = block.stream().mapToInt(Section::to).max().orElse(0);
            if (block.size() > 1) {
                for (Section section : block) {
                    List<Integer> missing = new ArrayList<>();
                    for (int n = from; n < section.from(); n++) {
                        missing.add(n);
                    }
                    for (int n = section.to() + 1; n <= to; n++) {
                        missing.add(n);
                    }
                    if (!missing.isEmpty()) {
                        // The missing questions are printed just before or just after what was found.
                        notes.add(new MissingQuestions(section.describe() + " covers Q" + section.from() + "–" + section.to()
                                + ", but its alternative sections cover Q" + from + "–" + to + " — "
                                + describeNumbers(missing) + " may be missing from it.",
                                missing.size(), section.firstPage() - 1, section.lastPage() + 1));
                    }
                }
            }
            if (previousEnd != null && from > previousEnd + 1) {
                List<Integer> missing = new ArrayList<>();
                for (int n = previousEnd + 1; n < from; n++) {
                    missing.add(n);
                }
                int firstPage = block.stream().mapToInt(Section::firstPage).min().orElse(previousLastPage);
                notes.add(new MissingQuestions(describeNumbers(missing) + " not found between Q" + previousEnd + " and Q" + from + ".",
                        missing.size(), previousLastPage, firstPage));
            }
            previousEnd = previousEnd == null ? to : Math.max(previousEnd, to);
            previousLastPage = Math.max(previousLastPage, block.stream().mapToInt(Section::lastPage).max().orElse(0));
        }
        return notes;
    }

    /** "Q57–60", "Q31–46, Q49" */
    private static String describeNumbers(List<Integer> numbers) {
        List<String> ranges = new ArrayList<>();
        int start = numbers.get(0);
        int prev = start;
        for (int k = 1; k <= numbers.size(); k++) {
            if (k < numbers.size() && numbers.get(k) == prev + 1) {
                prev = numbers.get(k);
                continue;
            }
            ranges.add(start == prev ? "Q" + start : "Q" + start + "–" + prev);
            if (k < numbers.size()) {
                start = numbers.get(k);
                prev = start;
            }
        }
        return String.join(", ", ranges);
    }

    private static String title(String language) {
        if (language == null || language.isEmpty()) {
            return "Unlabelled";
        }
        return language.charAt(0) + language.substring(1).toLowerCase();
    }

    /**
     * A passage heading that names a question range ("answer questions 75 to 79") should match the
     * questions linked to it — catches a passage linked to only some of its questions.
     */
    public static List<String> checkGroupHeadings(List<QuestionRow> rows, List<QuestionGroupRow> groups) {
        List<String> notes = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (QuestionGroupRow group : groups) {
            if (group.heading() == null || "SECTION".equals(group.kind()) || !seen.add(group.groupRef())) {
                continue;
            }
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+").matcher(normaliseDigits(group.heading()));
            List<Integer> found = new ArrayList<>();
            while (m.find() && found.size() < 2) {
                found.add(Integer.parseInt(m.group()));
            }
            if (found.size() < 2 || found.get(1) <= found.get(0) || found.get(1) - found.get(0) > 20) {
                continue;
            }
            int expected = found.get(1) - found.get(0) + 1;
            long linked = rows.stream().filter(r -> group.groupRef().equals(r.groupRef()))
                    .map(r -> numberKey(r.questionNumber())).distinct().count();
            if (linked != expected) {
                notes.add("A passage on page " + group.pageNumber() + " says it is for Q" + found.get(0) + "–" + found.get(1)
                        + ", but " + linked + " question" + (linked == 1 ? " is" : "s are")
                        + " linked to it — check its group in Question groups.");
            }
        }
        return notes;
    }

    /** Devanagari (०–९) and Arabic-Indic (٠–٩, ۰–۹) digits to ASCII. */
    private static String normaliseDigits(String text) {
        StringBuilder sb = new StringBuilder(text.length());
        for (char c : text.toCharArray()) {
            if (c >= '\u0966' && c <= '\u096F') {
                sb.append((char) ('0' + (c - '\u0966')));
            } else if (c >= '\u0660' && c <= '\u0669') {
                sb.append((char) ('0' + (c - '\u0660')));
            } else if (c >= '\u06F0' && c <= '\u06F9') {
                sb.append((char) ('0' + (c - '\u06F0')));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Numbering gaps on an ordinary paper, each located between the pages of its neighbours. */
    private static List<MissingQuestions> paperGaps(List<QuestionRow> rows) {
        // Per section: on a sectioned paper every section numbers from 1 again ("" = unsectioned).
        Map<String, Map<Integer, Integer>> pageByNumberBySection = new LinkedHashMap<>();
        Map<String, String> sectionLabel = new LinkedHashMap<>();
        for (QuestionRow row : rows) {
            Object[] parsed = sectionAndNumber(numberKey(row.questionNumber()));
            if (parsed != null) {
                String section = (String) parsed[0];
                pageByNumberBySection.computeIfAbsent(section, k -> new java.util.TreeMap<>())
                        .putIfAbsent((Integer) parsed[1], row.pageNumber() == null ? 0 : row.pageNumber());
                if (!section.isEmpty()) {
                    sectionLabel.putIfAbsent(section,
                            asciiDigits(row.questionNumber()).trim().replaceAll("\\s*\\d{1,4}\\s*[.)]?$", ""));
                }
            }
        }
        List<MissingQuestions> gaps = new ArrayList<>();
        for (Map.Entry<String, Map<Integer, Integer>> section : pageByNumberBySection.entrySet()) {
            Map<Integer, Integer> pageByNumber = section.getValue();
            String label = sectionLabel.get(section.getKey());
            Integer previous = null;
            for (Map.Entry<Integer, Integer> entry : pageByNumber.entrySet()) {
                int n = entry.getKey();
                if (previous != null && n > previous + 1) {
                    List<Integer> missing = new ArrayList<>();
                    for (int m = previous + 1; m < n; m++) {
                        missing.add(m);
                    }
                    String described = describeNumbers(missing);
                    String note = label != null
                            ? "Section " + label + ": " + described.replace("Q", "") + " not found."
                            : missing.size() == 1 ? "Question number " + missing.get(0) + " was not found."
                            : "Question numbers " + described.replace("Q", "") + " were not found.";
                    gaps.add(new MissingQuestions(note, missing.size(), pageByNumber.get(previous), entry.getValue()));
                }
                previous = n;
            }
        }
        if (gaps.stream().anyMatch(g -> g.note() != null && g.note().startsWith("Section "))) {
            return gaps; // one note per section — clearer than one combined line
        }
        if (gaps.size() > 1) {
            // One combined note, as before, but keep each range's pages for re-running.
            String combined = "Question numbers " + String.join(", ", gaps.stream()
                    .map(g -> g.note().replaceAll("^Question numbers? | (was|were) not found\\.$", "")).toList())
                    + " were not found.";
            List<MissingQuestions> withCombinedNote = new ArrayList<>();
            for (int i = 0; i < gaps.size(); i++) {
                MissingQuestions g = gaps.get(i);
                withCombinedNote.add(new MissingQuestions(i == 0 ? combined : null, g.count(), g.pageFrom(), g.pageTo()));
            }
            return withCombinedNote;
        }
        return gaps;
    }

    /**
     * The key two question numbers are compared by. Indian-script digits count as their value
     * ("१" = "1"). A number carrying a section label — "प्र.१ अ) 1" on a sectioned paper — keys as
     * "label#number", so questions only compare within their own section; otherwise "Q5", "05."
     * and "5" all key as "5".
     */
    public static String numberKey(String questionNumber) {
        if (questionNumber == null) {
            return "";
        }
        String value = asciiDigits(questionNumber).trim();
        Matcher sectioned = SECTIONED_NUMBER.matcher(value);
        if (sectioned.matches() && isSectionLabel(sectioned.group(1))) {
            return sectioned.group(1).replaceAll("\\s+", "") + "#" + Integer.parseInt(sectioned.group(2));
        }
        String digits = value.replaceAll("\\D", "");
        if (digits.isEmpty()) {
            return value;
        }
        try {
            return String.valueOf(Integer.parseInt(digits));
        } catch (NumberFormatException e) {
            return digits;
        }
    }

    /** "प्र.1 अ) 3" → label "प्र.1 अ)", number "3". */
    private static final java.util.regex.Pattern SECTIONED_NUMBER =
            java.util.regex.Pattern.compile("^(.*[^\\d\\s])\\s*(\\d{1,4})\\s*[.)]?$", java.util.regex.Pattern.DOTALL);

    /** A label names a section when it holds a number or a bracket ("प्र.1 अ)", "Q.2 (B)"); a bare
     * prefix like "Q" or "Q." is just how the paper writes numbers. */
    private static boolean isSectionLabel(String label) {
        return label.matches(".*\\d.*") || label.contains(")") || label.contains("(");
    }

    /** Any Unicode decimal digit (Devanagari, Gujarati, …) as its ASCII digit. */
    public static String asciiDigits(String text) {
        StringBuilder out = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            out.append(Character.isDigit(cp) ? (char) ('0' + Character.digit(cp, 10)) : new String(Character.toChars(cp)));
            i += Character.charCount(cp);
        }
        return out.toString();
    }

    /** The section part of a key ("" for an unsectioned number) and its number, or null if the key
     * isn't numeric. */
    public static Object[] sectionAndNumber(String key) {
        int hash = key.lastIndexOf('#');
        String section = hash < 0 ? "" : key.substring(0, hash);
        String number = hash < 0 ? key : key.substring(hash + 1);
        return number.matches("\\d+") ? new Object[] {section, Integer.parseInt(number)} : null;
    }
}
