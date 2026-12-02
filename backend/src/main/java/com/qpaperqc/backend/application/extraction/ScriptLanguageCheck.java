package com.qpaperqc.backend.application.extraction;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Deterministic guard on the language labels of SINGLE (printed-once) questions, based on the script
 * the text is actually written in — the AI decides the label, but the script can't lie. Nothing is
 * relabelled in what is saved: {@link #suggestedLanguage} is stored with the question and Paper QC
 * asks a person to change or keep the label (no automatic corrections). {@link #apply} relabels a
 * copy only to measure a batch's quality during extraction.
 * <ul>
 *   <li>Arabic script is labelled URDU, Latin script ENGLISH; Devanagari text labelled ENGLISH or URDU
 *       becomes HINDI (Sanskrit/Marathi labels are kept — Devanagari can't tell them apart);</li>
 *   <li>a page whose single-language questions come out in different scripts is reported for review
 *       — on a real paper that meant some questions printed in Urdu had been returned translated
 *       into English, which must never happen (type exactly as printed).</li>
 * </ul>
 * PAIRED questions are never relabelled: they are tagged by column on purpose, so a column printed
 * in the wrong language is still caught by the QC rules.
 */
public final class ScriptLanguageCheck {

    enum Script { LATIN, DEVANAGARI, ARABIC }

    public record Result(List<QuestionRow> rows, List<String> notes) {
    }

    private ScriptLanguageCheck() {
    }

    public static Result apply(List<QuestionRow> rows) {
        List<QuestionRow> corrected = new ArrayList<>(rows.size());
        for (QuestionRow row : rows) {
            corrected.add(QuestionRow.SINGLE.equals(row.layout()) ? relabel(row) : row);
        }

        List<String> notes = new ArrayList<>();
        mixedScriptPages(corrected).forEach((page, scripts) -> notes.add("Page " + page
                + ": questions printed in one language came out in different scripts ("
                + String.join(", ", scripts.stream().map(Script::name).map(ScriptLanguageCheck::title).toList())
                + ") — possible translation, which is not allowed; check them against the page."));
        return new Result(corrected, notes);
    }

    /**
     * A passage / figure shared by single-language questions takes their (script-checked) language,
     * so the group and its questions always agree; groups of translated pairs are left as tagged.
     */
    public static List<QuestionGroupRow> alignGroups(List<QuestionGroupRow> groups, List<QuestionRow> rows) {
        Map<String, String> singleLanguageByRef = new LinkedHashMap<>();
        Set<String> pairedRefs = new LinkedHashSet<>();
        for (QuestionRow row : rows) {
            if (row.groupRef() == null) {
                continue;
            }
            if (QuestionRow.SINGLE.equals(row.layout())) {
                singleLanguageByRef.putIfAbsent(row.groupRef(), row.language());
            } else {
                pairedRefs.add(row.groupRef());
            }
        }
        List<QuestionGroupRow> aligned = new ArrayList<>(groups.size());
        for (QuestionGroupRow group : groups) {
            String language = singleLanguageByRef.get(group.groupRef());
            if (language == null || pairedRefs.contains(group.groupRef()) || language.equals(group.language())) {
                aligned.add(group);
            } else {
                aligned.add(new QuestionGroupRow(group.groupRef(), group.kind(), language, group.heading(), group.text(),
                        group.pageNumber(), group.imageBox()));
            }
        }
        return aligned;
    }

    /**
     * Pages whose single-language questions came out in more than one script — the sign of a
     * question translated instead of typed as printed (the NO TRANSLATION rule). Used both to flag
     * for review and, per extraction batch, to re-run a batch that broke the rule.
     */
    public static Map<Integer, Set<Script>> mixedScriptPages(List<QuestionRow> rows) {
        Map<Integer, Set<Script>> scriptsByPage = new LinkedHashMap<>();
        for (QuestionRow row : rows) {
            Script script = QuestionRow.SINGLE.equals(row.layout()) ? dominantScript(row.question()) : null;
            if (script != null && row.pageNumber() != null) {
                scriptsByPage.computeIfAbsent(row.pageNumber(), k -> new LinkedHashSet<>()).add(script);
            }
        }
        scriptsByPage.values().removeIf(scripts -> scripts.size() < 2);
        return scriptsByPage;
    }

    /**
     * The label a SINGLE question's script points to when it disagrees with the AI's label, else null:
     * Arabic script → URDU, Latin → ENGLISH, Devanagari labelled English/Urdu → HINDI (Sanskrit and
     * Marathi labels are kept — Devanagari can't tell them apart). Paired questions: always null.
     */
    public static String suggestedLanguage(QuestionRow row) {
        if (!QuestionRow.SINGLE.equals(row.layout())) {
            return null;
        }
        Script script = dominantScript(row.question());
        if (script == null) {
            return null;
        }
        String label = row.language() == null ? "" : row.language().toUpperCase();
        String fixed = switch (script) {
            case ARABIC -> "URDU".equals(label) ? null : "URDU";
            case LATIN -> "ENGLISH".equals(label) ? null : "ENGLISH";
            case DEVANAGARI -> ("ENGLISH".equals(label) || "URDU".equals(label) || label.isEmpty()) ? "HINDI" : null;
        };
        return fixed == null || Objects.equals(fixed, row.language()) ? null : fixed;
    }

    private static QuestionRow relabel(QuestionRow row) {
        String fixed = suggestedLanguage(row);
        if (fixed == null) {
            return row;
        }
        return new QuestionRow(row.questionNumber(), fixed, row.question(), row.options(), row.optionLabels(),
                row.correctAnswer(), row.pageNumber(), row.hasImage(), row.imageBox(), row.groupRef(), row.layout(),
                row.column());
    }

    /** The script most of the text's letters are in (math, digits and punctuation ignored). */
    static Script dominantScript(String text) {
        if (text == null) {
            return null;
        }
        int latin = 0;
        int devanagari = 0;
        int arabic = 0;
        String plain = text.replaceAll("\\$[^$]*\\$", " ");
        for (int i = 0; i < plain.length(); i++) {
            char c = plain.charAt(i);
            if (c >= 0x0900 && c <= 0x097F) {
                devanagari++;
            } else if ((c >= 0x0600 && c <= 0x06FF) || (c >= 0x0750 && c <= 0x077F) || (c >= 0xFB50 && c <= 0xFEFF)) {
                arabic++;
            } else if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) {
                latin++;
            }
        }
        int max = Math.max(latin, Math.max(devanagari, arabic));
        if (max < 3) {
            return null; // too little text to judge
        }
        return max == arabic ? Script.ARABIC : max == devanagari ? Script.DEVANAGARI : Script.LATIN;
    }

    private static String title(String name) {
        return name.charAt(0) + name.substring(1).toLowerCase();
    }
}
