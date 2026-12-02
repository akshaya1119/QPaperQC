package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.storage.FileStorageService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Field;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DuplicateQuestionProcessorTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final GeminiQcClient client = mock(GeminiQcClient.class);
    private final QcSecondPassVerifier verifier = mock(QcSecondPassVerifier.class);
    private final DuplicateQuestionProcessor processor = new DuplicateQuestionProcessor(client, verifier,
            mock(ManuscriptProcessingTransactionRepository.class), mock(FileStorageService.class));

    @Test
    void identicalQuestionWithSameOptionsInAnyOrderIsADuplicate() {
        noAiCandidates();
        List<DetectedQcError> errors = run(
                question("1", "Capital of India is", "Delhi", "Mumbai", "Pune", "Agra"),
                question("2", "Capital of India is", "agra.", "Pune", "Delhi", "Mumbai"));

        assertEquals(2, errors.size());
        assertTrue(errors.stream().allMatch(e -> "DUPLICATE".equals(e.category()) && !e.lowerSeverity()));
    }

    @Test
    void identicalQuestionWithDifferentOptionsIsAProbableDuplicate() {
        noAiCandidates();
        List<DetectedQcError> errors = run(
                question("1", "Which is correct?", "A", "B", "C", "D"),
                question("2", "Which is correct?", "W", "X", "Y", "Z"));

        assertEquals(2, errors.size());
        assertTrue(errors.stream().allMatch(e -> "PROBABLE_DUPLICATE".equals(e.category()) && e.lowerSeverity()));
        assertTrue(errors.get(0).description().startsWith("Probable duplicate: 1 and 2"));
    }

    @Test
    void theRecheckVerdictDecidesDuplicateProbableOrNeither() {
        when(client.call(anyString(), anyString(), any())).thenReturn(JSON.readTree("""
                {"duplicatePairs":[{"questionKeyA":"S3","questionKeyB":"S4","reason":"r"},
                                   {"questionKeyA":"S1","questionKeyB":"S2","reason":"r"},
                                   {"questionKeyA":"S5","questionKeyB":"S6","reason":"r"}]}"""));
        when(verifier.classify(any(), anyString(), any(), anyString(), anyString(), any())).thenAnswer(inv -> {
            String text = inv.getArgument(4);
            String verdict = text.contains("Q12:") ? "DUPLICATE" : text.contains("Q5:") ? "PROBABLE_DUPLICATE" : "NOT_DUPLICATE";
            return JSON.readTree("{\"verdict\":\"" + verdict + "\",\"reasoning\":\"because\"}");
        });

        List<DetectedQcError> errors = run(
                question("5", "Significance of social studies is", "a", "b", "c", "d"),
                question("6", "Teaching social studies is significant for", "e", "f", "g", "h"),
                question("12", "The nature of social studies is", "a", "b", "c", "d"),
                question("16", "Social studies is", "a", "b", "c", "d"),
                question("47", "An ideal teacher must have", "a", "b", "c", "d"),
                question("48", "Most important quality of a teacher", "e", "f", "g", "h"));

        assertEquals(4, errors.size());
        assertEquals(2, errors.stream().filter(e -> "DUPLICATE".equals(e.category())).count());
        assertEquals(2, errors.stream().filter(e -> "PROBABLE_DUPLICATE".equals(e.category())).count());
        assertFalse(errors.stream().anyMatch(e -> "47".equals(e.questionNumber())));
    }

    private void noAiCandidates() {
        when(client.call(anyString(), anyString(), any())).thenReturn(JSON.readTree("{\"duplicatePairs\":[]}"));
    }

    private List<DetectedQcError> run(ExtractedQuestion... questions) {
        QcProcessingContext context = new QcProcessingContext("PM-TEST", UUID.randomUUID(), "Subject", "tester",
                "ENGLISH", null, mock(QcRunProgressStore.class), new LinkedHashSet<>(), List.of());
        return processor.process(List.of(questions), null, context, false);
    }

    private static ExtractedQuestion question(String number, String text, String... options) {
        ExtractedQuestion q = new ExtractedQuestion();
        q.setQuestionNumber(number);
        q.setLanguage("ENGLISH");
        q.setQuestion(text);
        q.setOptions(new java.util.ArrayList<>(List.of(options)));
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
