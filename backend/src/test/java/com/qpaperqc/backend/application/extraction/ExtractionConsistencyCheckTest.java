package com.qpaperqc.backend.application.extraction;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ExtractionConsistencyCheckTest {

    private static QuestionRow q(String number, String language, String layout) {
        return new QuestionRow(number, language, "text", List.of("a", "b"), List.of(), null, 1, null, null, null, layout, null);
    }

    @Test
    void mixedPaperWithCleanPairsAndSinglesHasNothingToReview() {
        List<QuestionRow> rows = List.of(
                q("1", "HINDI", "PAIRED"), q("1", "ENGLISH", "PAIRED"),
                q("2", "HINDI", "PAIRED"), q("2", "ENGLISH", "PAIRED"),
                q("3", "HINDI", "SINGLE"), q("4", "HINDI", "SINGLE"),
                q("5", "ENGLISH", "SINGLE"), q("6", "ENGLISH", "SINGLE"));

        assertTrue(ExtractionConsistencyCheck.check(rows, true).isEmpty());
    }

    @Test
    void flagsBrokenPairsDuplicatesAndGaps() {
        List<QuestionRow> rows = List.of(
                q("1", "HINDI", "PAIRED"), q("1", "HINDI", "PAIRED"),     // both copies tagged Hindi
                q("2", "ENGLISH", "PAIRED"),                              // partner missing
                q("3", "HINDI", "SINGLE"), q("3", "ENGLISH", "SINGLE"),   // alternative sections — allowed
                q("3", "URDU", "SINGLE"),
                q("6", "ENGLISH", "SINGLE"));                             // 4–5 missing

        List<String> notes = ExtractionConsistencyCheck.check(rows, true);

        assertEquals("Q4–5 not found between Q3 and Q6.", notes.get(0)); // section-aware check (paper has single-language sections)
        assertTrue(notes.stream().anyMatch(n -> n.startsWith("Q1 ")), notes.toString());
        assertTrue(notes.stream().anyMatch(n -> n.contains("Q2 is marked as a translated pair but only the ENGLISH copy")), notes.toString());
        assertTrue(notes.stream().noneMatch(n -> n.startsWith("Q3")), notes.toString());
        assertEquals(3, notes.size(), notes.toString());
    }

    @Test
    void alternativeSectionThatIsMissingQuestionsIsReported() {
        List<QuestionRow> rows = new java.util.ArrayList<>();
        for (int n = 31; n <= 40; n++) rows.add(q(String.valueOf(n), "HINDI", "SINGLE"));
        for (int n = 35; n <= 40; n++) rows.add(q(String.valueOf(n), "ENGLISH", "SINGLE")); // 31–34 skipped

        List<String> notes = ExtractionConsistencyCheck.check(rows, true);

        assertTrue(notes.stream().anyMatch(n -> n.contains("English section") && n.contains("Q31–34 may be missing")), notes.toString());
    }

    @Test
    void monolingualOnlyFlagsDuplicatesAndGaps() {
        List<QuestionRow> rows = List.of(q("01", "HINDI", null), q("2", "HINDI", null), q("2", "HINDI", null), q("4", "HINDI", null));

        List<String> notes = ExtractionConsistencyCheck.check(rows, false);

        assertEquals(List.of("Question number 3 was not found.", "Q2 was extracted 2 times — check for a duplicate or a misread number."), notes);
    }

    @Test
    void gapsPointAtWhereTheMissingQuestionsBelong() {
        // Hindi section has Q31–40; the English alternative lost Q36 and its last question, Q40.
        List<QuestionRow> rows = new java.util.ArrayList<>();
        for (int n = 31; n <= 40; n++) {
            rows.add(q(String.valueOf(n), "HINDI", "SINGLE"));
        }
        for (int n = 31; n <= 39; n++) {
            if (n != 36) {
                rows.add(q(String.valueOf(n), "ENGLISH", "SINGLE"));
            }
        }
        List<ExtractionConsistencyCheck.Gap> gaps = ExtractionConsistencyCheck.findGaps(rows, true);

        assertEquals(2, gaps.size(), gaps.toString());
        ExtractionConsistencyCheck.Gap q36 = gaps.get(0);
        assertEquals(36, q36.fromNumber());
        assertEquals("35", rows.get(q36.anchorIndex()).questionNumber());
        assertEquals("ENGLISH", q36.language());
        assertTrue(!q36.before());
        ExtractionConsistencyCheck.Gap q40 = gaps.get(1);
        assertEquals(40, q40.fromNumber());
        assertEquals("39", rows.get(q40.anchorIndex()).questionNumber());
    }

    @Test
    void gapInTranslatedPairsGoesAfterBothCopies() {
        List<QuestionRow> rows = List.of(
                q("1", "HINDI", "PAIRED"), q("1", "ENGLISH", "PAIRED"),
                q("4", "HINDI", "PAIRED"), q("4", "ENGLISH", "PAIRED"));
        List<ExtractionConsistencyCheck.Gap> gaps = ExtractionConsistencyCheck.findGaps(rows, true);

        assertEquals(1, gaps.size());
        assertEquals(2, gaps.get(0).fromNumber());
        assertEquals(3, gaps.get(0).toNumber());
        assertEquals(1, gaps.get(0).anchorIndex());
        assertEquals(null, gaps.get(0).language());
    }

    @Test
    void gapBetweenBlocksOfSections() {
        List<QuestionRow> rows = List.of(
                q("1", "HINDI", "SINGLE"), q("2", "HINDI", "SINGLE"),
                q("1", "ENGLISH", "SINGLE"), q("2", "ENGLISH", "SINGLE"),
                q("5", "HINDI", "PAIRED"), q("5", "ENGLISH", "PAIRED"));
        List<ExtractionConsistencyCheck.Gap> gaps = ExtractionConsistencyCheck.findGaps(rows, true);

        assertEquals(1, gaps.size(), gaps.toString());
        assertEquals(3, gaps.get(0).fromNumber());
        assertEquals(4, gaps.get(0).toNumber());
        assertEquals(3, gaps.get(0).anchorIndex());
    }

    @Test
    void numberKeysReadIndianDigitsAndKeepSectionsApart() {
        assertEquals("1", ExtractionConsistencyCheck.numberKey("१"));
        assertEquals("35", ExtractionConsistencyCheck.numberKey("35"));
        assertEquals("5", ExtractionConsistencyCheck.numberKey("Q5"));
        assertEquals("5", ExtractionConsistencyCheck.numberKey("05."));
        assertEquals("प्र.1अ)#1", ExtractionConsistencyCheck.numberKey("प्र.१ अ) 1"));
        assertEquals("प्र.1अ)#1", ExtractionConsistencyCheck.numberKey("प्र.१ अ) १"));
        assertEquals("प्र.2अ)#1", ExtractionConsistencyCheck.numberKey("प्र.२ अ) 1"));
    }

    @Test
    void sectionedPaperReusesNumbersWithoutDuplicateWarnings() {
        List<QuestionRow> rows = List.of(
                q("प्र.१ अ) 1", "MARATHI", null), q("प्र.१ अ) 2", "MARATHI", null), q("प्र.१ अ) ३", "MARATHI", null),
                q("प्र.१ ब) 1", "MARATHI", null), q("प्र.१ ब) 2", "MARATHI", null),
                q("प्र.२ अ) 1", "MARATHI", null), q("प्र.२ अ) 3", "MARATHI", null));

        List<String> notes = ExtractionConsistencyCheck.check(rows, false);

        assertEquals(1, notes.size(), notes.toString()); // only the gap: प्र.२ अ) 2
        assertTrue(notes.get(0).contains("प्र.2 अ)") && notes.get(0).contains("2 not found"), notes.toString());
    }
}
