package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 5017.pdf: Q50 was read as "10", so the paper had two questions numbered 10, and findings matched
 * back by number put the real Q10's corrections (गुरु गोविंद सिंह …) on the other "10". Findings are
 * now matched by a per-call reference key. The same paper's garbled Q68 got an invented song as its
 * "correction"; a suggestion that rewrites rather than corrects is now withheld.
 */
class GrammarFindingMatchingTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final GeminiQcClient client = mock(GeminiQcClient.class);
    private final GrammarCheckProcessor processor = new GrammarCheckProcessor(client);

    @Test
    void aFindingLandsOnTheQuestionItsKeyNames_evenWhenTwoQuestionsShareANumber() {
        ExtractedQuestion realQ10 = question("10", "गुरु गोविंद सिंह का जनम कब हुआ था?");
        ExtractedQuestion misreadQ50 = question("10", "गुलशन बावरा किस क्षेत्र से जुड़े थे?");
        when(client.call(anyString(), anyString(), any())).thenAnswer(inv -> {
            String userText = inv.getArgument(1);
            assertTrue(userText.contains("[S1] Q10: गुरु"));
            assertTrue(userText.contains("[S2] Q10: गुलशन"));
            return JSON.readTree("""
                    {"findings":[{"questionKey":"S1","issueType":"SPELLING","target":"QUESTION",
                      "description":"जनम → जन्म","suggestedCorrection":"गुरु गोविंद सिंह का जन्म कब हुआ था?"},
                     {"questionKey":"10","issueType":"SPELLING","target":"QUESTION",
                      "description":"a printed number, not a key","suggestedCorrection":"x"}]}""");
        });

        List<DetectedQcError> errors = run(realQ10, misreadQ50);

        assertEquals(1, errors.size());
        assertEquals(realQ10.getId(), errors.get(0).questionId());
        assertEquals("गुरु गोविंद सिंह का जन्म कब हुआ था?", errors.get(0).suggestedCorrection());
    }

    @Test
    void aSuggestionThatRewritesGarbledTextIsWithheld() {
        ExtractedQuestion q68 = question("68", "लय की आदर हीदी है, यह गीत किस फिल्म का है?");
        when(client.call(anyString(), anyString(), any())).thenReturn(JSON.readTree("""
                {"findings":[{"questionKey":"S1","issueType":"SPELLING","target":"QUESTION","description":"lyrics misspelt",
                  "suggestedCorrection":"जो बात तुझमें है, तेरी तस्वीर में नहीं — यह गीत किस फिल्म का है?"}]}"""));

        DetectedQcError error = run(q68).get(0);

        assertEquals(QcSuggestionGuard.UNREADABLE_CATEGORY, error.category());
        assertNull(error.suggestedCorrection()); // nothing a click or a bulk accept can write in
        assertTrue(error.description().startsWith("Unreadable — check against scan"));
        assertEquals("जो बात तुझमें है, तेरी तस्वीर में नहीं — यह गीत किस फिल्म का है?", error.expectedValue()); // the labelled guess
        assertTrue(error.description().contains("AI's guess (not checked)"));
    }

    @Test
    void smallCorrectionsAreNotTreatedAsRewrites() {
        assertFalse(QcSuggestionGuard.isRewrite("teh", "the"));
        assertFalse(QcSuggestionGuard.isRewrite("गुरु गोविंद सिंह का जनम कब हुआ था?", "गुरु गोविंद सिंह का जन्म कब हुआ था?"));
        assertFalse(QcSuggestionGuard.isRewrite("Which of the following are not a mammal", "Which of the following is not a mammal?"));
        assertTrue(QcSuggestionGuard.isRewrite("लय की आदर हीदी है", "जो बात तुझमें है, तेरी तस्वीर में नहीं"));
    }

    @Test
    void anUnreadableReportFromTheAiCarriesNoSuggestion() {
        when(client.call(anyString(), anyString(), any())).thenReturn(JSON.readTree("""
                {"findings":[{"questionKey":"S1","issueType":"SPELLING","target":"QUESTION",
                  "description":"Unreadable — check against scan","suggestedCorrection":"some guess"}]}"""));

        DetectedQcError error = run(question("3", "कखग घङच छजझ")).get(0);

        assertEquals(QcSuggestionGuard.UNREADABLE_CATEGORY, error.category());
        assertNull(error.suggestedCorrection());
        assertEquals("some guess", error.expectedValue());
    }

    @Test
    void keysNeverMatchABareNumber() {
        QcQuestionKeys keys = QcQuestionKeys.of(List.of(question("1", "a"), question("2", "b")));
        assertNull(keys.find("2"));
        assertEquals("b", keys.find(" [s2] ").getQuestion());
        assertNull(keys.find("S3"));
    }

    private List<DetectedQcError> run(ExtractedQuestion... questions) {
        QcProcessingContext context = new QcProcessingContext("PM-TEST", UUID.randomUUID(), "Subject", "tester",
                "HINDI", null, mock(QcRunProgressStore.class), new LinkedHashSet<>(), List.of());
        return processor.process(List.of(questions), null, context, false);
    }

    private static ExtractedQuestion question(String number, String text) {
        ExtractedQuestion q = new ExtractedQuestion();
        q.setQuestionNumber(number);
        q.setLanguage("HINDI");
        q.setQuestion(text);
        q.setOptions(new ArrayList<>(List.of("क", "ख", "ग", "घ")));
        try {
            Field id = ExtractedQuestion.class.getDeclaredField("id");
            id.setAccessible(true);
            id.set(q, UUID.randomUUID());
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        return q;
    }
}
