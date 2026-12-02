package com.qpaperqc.backend.application.extraction;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TwoColumnRowsTest {

    private static QuestionRow q(String number, String language, String layout, String column, int page) {
        return new QuestionRow(number, language, "text " + number, List.of("a", "b"), List.of(), null, page, null, null, null,
                layout, column);
    }

    private static String describe(TwoColumnRows.Row row) {
        return label(row.left()) + " | " + label(row.right());
    }

    private static String label(QuestionRow q) {
        return q == null ? "-" : q.questionNumber() + q.language().charAt(0);
    }

    @Test
    void pairsSideBySideThenSingleSectionsAsPrintedWithRepeatedNumbers() {
        List<QuestionRow> rows = List.of(
                q("1", "HINDI", "PAIRED", "LEFT", 3), q("1", "ENGLISH", "PAIRED", "RIGHT", 3),
                q("2", "HINDI", "PAIRED", "LEFT", 3), q("2", "ENGLISH", "PAIRED", "RIGHT", 3),
                // Hindi section, page 10: 41–42 left column, 45–46 right column
                q("41", "HINDI", "SINGLE", "LEFT", 10), q("42", "HINDI", "SINGLE", "LEFT", 10),
                q("45", "HINDI", "SINGLE", "RIGHT", 10), q("46", "HINDI", "SINGLE", "RIGHT", 10),
                // English section reuses 41: page 14, 41 left, 43–44 right
                q("41", "ENGLISH", "SINGLE", "LEFT", 14),
                q("43", "ENGLISH", "SINGLE", "RIGHT", 14), q("44", "ENGLISH", "SINGLE", "RIGHT", 14),
                q("91", "HINDI", "PAIRED", "LEFT", 34), q("91", "ENGLISH", "PAIRED", "RIGHT", 34));

        List<String> layout = TwoColumnRows.build(rows).stream().map(TwoColumnRowsTest::describe).toList();

        assertEquals(List.of(
                "1E | 1H", "2E | 2H",
                "41H | 45H", "42H | 46H",
                "41E | 43E", "- | 44E",
                "91E | 91H"), layout);
    }
}
