package com.qpaperqc.backend.application;

import com.qpaperqc.backend.application.extraction.QuestionRow;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PaperNumberingTest {

    /** LandLaws26 (3309.pdf): three handwritten Hindi numbers misread — 34→३५, 39→३१, 40→५००. */
    @Test
    void misreadHindiNumbersAreSuggestedFromTheirEnglishCopyAndAreNotGaps() {
        Map<Integer, String> hindiAs = Map.of(34, "३५", 39, "३१", 40, "५००");
        List<QuestionRow> rows = new ArrayList<>();
        for (int n = 1; n <= 100; n++) {
            rows.add(row(String.valueOf(n), "ENGLISH"));
            rows.add(row(hindiAs.getOrDefault(n, String.valueOf(n)), "HINDI"));
        }
        PaperNumbering.Result result = PaperNumbering.analyse(rows, true, 100);

        assertEquals(0, result.missingCount(), "nothing is missing — 399 was the misread ५००");
        assertTrue(result.gaps().isEmpty());
        assertEquals(List.of("34", "39", "40"), result.misreads().stream().map(PaperNumbering.Misread::suggested).toList());
        assertTrue(result.misreads().stream().allMatch(m -> "HINDI".equals(m.language())));
        assertTrue(result.misreads().get(2).note().contains("English copy is Q40"), result.misreads().get(2).note());
    }

    @Test
    void aHindiCopyMissingNextToItsEnglishIsAOneLanguageGap() {
        List<QuestionRow> rows = new ArrayList<>();
        for (int n = 1; n <= 6; n++) {
            rows.add(row(String.valueOf(n), "ENGLISH"));
            if (n != 4) {
                rows.add(row(String.valueOf(n), "HINDI"));
            }
        }
        PaperNumbering.Result result = PaperNumbering.analyse(rows, true, 6);
        assertEquals(1, result.missingCount());
        assertEquals(1, result.gaps().size());
        assertEquals(4, result.gaps().get(0).fromNumber());
        assertEquals("HINDI", result.gaps().get(0).language());
        assertTrue(result.misreads().isEmpty());
    }

    @Test
    void aQuestionMissingInBothLanguagesIsOneWholeGap() {
        List<QuestionRow> rows = new ArrayList<>();
        for (int n = 1; n <= 6; n++) {
            if (n != 4) {
                rows.add(row(String.valueOf(n), "ENGLISH"));
                rows.add(row(String.valueOf(n), "HINDI"));
            }
        }
        PaperNumbering.Result result = PaperNumbering.analyse(rows, true, 6);
        assertEquals(1, result.missingCount());
        assertNull(result.gaps().get(0).language());
        assertEquals(5, result.gaps().get(0).anchorIndex(), "after the Hindi copy of Q3");
    }

    @Test
    void oneLanguagePaperSuggestsTheNumberThatFitsTheSlot() {
        List<QuestionRow> rows = new ArrayList<>();
        for (String n : List.of("1", "2", "8", "4", "5")) {
            rows.add(row(n, "ENGLISH"));
        }
        PaperNumbering.Result result = PaperNumbering.analyse(rows, false, 5);
        assertEquals(1, result.misreads().size());
        assertEquals("3", result.misreads().get(0).suggested());
        assertEquals(0, result.missingCount());
    }

    @Test
    void renumberedQuestionStaysBesideItsTranslationOrMovesIntoPlace() {
        List<ExtractedQuestion> paper = paper("33:ENGLISH", "33:HINDI", "34:ENGLISH", "३५:HINDI", "35:ENGLISH", "35:HINDI");
        // Hindi ३५ beside English 34, corrected to 34: already in place.
        paper.get(3).setQuestionNumber("34");
        assertEquals(numbers(paper), numbers(PaperQcService.reorder(paper, paper.get(3), true)));

        // A Hindi copy found at the end goes beside its English copy.
        List<ExtractedQuestion> stray = paper("33:ENGLISH", "34:ENGLISH", "34:HINDI", "33:HINDI");
        assertEquals(List.of("33:ENGLISH", "33:HINDI", "34:ENGLISH", "34:HINDI"),
                numbers(PaperQcService.reorder(stray, stray.get(3), true)));

        // 5001: Q35–36 read before Q31 — "Move into place" moves each pair, both copies together.
        List<ExtractedQuestion> order = paper("30:ENGLISH", "30:HINDI", "35:ENGLISH", "35:HINDI", "36:ENGLISH", "36:HINDI",
                "31:ENGLISH", "31:HINDI", "34:ENGLISH", "34:HINDI", "37:ENGLISH", "37:HINDI");
        List<ExtractedQuestion> once = PaperQcService.reorder(order, order.get(2), true);
        List<ExtractedQuestion> twice = PaperQcService.reorder(once, once.stream().filter(q -> q.getQuestionNumber().equals("36")).findFirst().orElseThrow(), true);
        assertEquals(List.of("30:ENGLISH", "30:HINDI", "31:ENGLISH", "31:HINDI", "34:ENGLISH", "34:HINDI",
                "35:ENGLISH", "35:HINDI", "36:ENGLISH", "36:HINDI", "37:ENGLISH", "37:HINDI"), numbers(twice));

        // One-language paper: Q2 found at the end moves before Q3.
        List<ExtractedQuestion> mono = paper("1:", "3:", "4:", "2:");
        assertEquals(List.of("1:", "2:", "3:", "4:"), numbers(PaperQcService.reorder(mono, mono.get(3), false)));
    }

    private static List<ExtractedQuestion> paper(String... entries) {
        List<ExtractedQuestion> list = new ArrayList<>();
        for (String entry : entries) {
            String[] parts = entry.split(":", -1);
            list.add(question(parts[0], parts[1].isEmpty() ? null : parts[1]));
        }
        return list;
    }

    private static List<String> numbers(List<ExtractedQuestion> list) {
        return list.stream().map(q -> q.getQuestionNumber() + ":" + (q.getLanguage() == null ? "" : q.getLanguage())).toList();
    }

    private static QuestionRow row(String number, String language) {
        return new QuestionRow(number, language, "Q " + number, List.of("a", "b"), List.of(), null, 1, false, null, null,
                QuestionRow.PAIRED, null);
    }

    private static ExtractedQuestion question(String number, String language) {
        ExtractedQuestion q = new ExtractedQuestion();
        q.setQuestionNumber(number);
        q.setLanguage(language);
        return q;
    }
}
