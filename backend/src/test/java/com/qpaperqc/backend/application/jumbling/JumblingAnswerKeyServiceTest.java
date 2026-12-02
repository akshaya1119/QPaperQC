package com.qpaperqc.backend.application.jumbling;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRunCopy;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Pure fixture tests for {@link JumblingAnswerKeyService#buildAnswerRows} — no DB/Spring context,
 * same convention as {@link JumblingMappingBuilderTest}. */
class JumblingAnswerKeyServiceTest {

    private static final List<List<String>> QUESTION_SLICES = List.of(List.of("05", "06"));
    private static final Map<String, List<String>> OPTION_LABELS = Map.of(
            "05", List.of("A", "B", "C", "D"),
            "06", List.of("A", "B", "C", "D"));

    private static JumblingContextResolver.Context context() {
        return new JumblingContextResolver.Context(4, 1, QUESTION_SLICES, OPTION_LABELS, 2);
    }

    private static JumblingRunCopy copy(List<Integer> pageOrder, List<String> questionOrder, List<String> optionOrder) {
        JumblingRunCopy copy = new JumblingRunCopy();
        copy.setPageOrder(pageOrder);
        copy.setQuestionOrder(questionOrder);
        copy.setOptionOrder(optionOrder);
        return copy;
    }

    @Test
    void identityMapping_masterAnswerLandsInTheSameLetterSlot() {
        // No option reorder (Logic 1/2): master's correct answer letter is also the copy's answer letter.
        JumblingRunCopy runCopy = copy(List.of(1), List.of("05", "06"), List.of());
        Map<String, String> masterAnswers = Map.of("05", "C", "06", "A");

        List<JumblingAnswerKeyService.AnswerRow> rows =
                JumblingAnswerKeyService.buildAnswerRows(runCopy, context(), masterAnswers);

        assertEquals(List.of(
                new JumblingAnswerKeyService.AnswerRow("01", "C"),
                new JumblingAnswerKeyService.AnswerRow("02", "A")
        ), rows);
    }

    @Test
    void optionReorder_findsWhicheverSlotTheCorrectOptionLandedIn() {
        // Question "05"'s new slot order is B,C,A,D (original letter now sitting in each slot A,B,C,D).
        // Master's correct answer for "05" is "A" — the original "A" content now sits in slot C.
        JumblingRunCopy runCopy = copy(List.of(1), List.of("05", "06"),
                List.of("B,C,A,D", "D,A,B,C"));
        Map<String, String> masterAnswers = Map.of("05", "A", "06", "D");

        List<JumblingAnswerKeyService.AnswerRow> rows =
                JumblingAnswerKeyService.buildAnswerRows(runCopy, context(), masterAnswers);

        assertEquals("C", rows.get(0).correctAnswer());
        // "06"'s new slot order is D,A,B,C — original "D" now sits in slot A.
        assertEquals("A", rows.get(1).correctAnswer());
    }

    @Test
    void questionRenumbering_isReflectedInTheAnswerRowsQuestionNumber() {
        // Copy's question order is reversed relative to master ("06" then "05").
        JumblingRunCopy runCopy = copy(List.of(1), List.of("06", "05"), List.of());
        Map<String, String> masterAnswers = Map.of("05", "B", "06", "D");

        List<JumblingAnswerKeyService.AnswerRow> rows =
                JumblingAnswerKeyService.buildAnswerRows(runCopy, context(), masterAnswers);

        assertEquals(new JumblingAnswerKeyService.AnswerRow("01", "D"), rows.get(0));
        assertEquals(new JumblingAnswerKeyService.AnswerRow("02", "B"), rows.get(1));
    }

    @Test
    void missingMasterAnswer_throwsClearly() {
        JumblingRunCopy runCopy = copy(List.of(1), List.of("05", "06"), List.of());
        Map<String, String> masterAnswers = Map.of("05", "C");

        IllegalStateException ex = org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> JumblingAnswerKeyService.buildAnswerRows(runCopy, context(), masterAnswers));
        org.junit.jupiter.api.Assertions.assertTrue(ex.getMessage().contains("06"));
    }
}
