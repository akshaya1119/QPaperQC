package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcError;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentBatch;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ExtractedQuestionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcErrorRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.MasterContentBatchRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.TransactionLogRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class QuestionQcServiceTest {

    private final ManuscriptQcService qc = mock(ManuscriptQcService.class);
    private final ExtractedQuestionRepository questions = mock(ExtractedQuestionRepository.class);
    private final MasterContentBatchRepository batches = mock(MasterContentBatchRepository.class);
    private final TransactionLogService log = mock(TransactionLogService.class);
    private QuestionQcService service;
    private ExtractedQuestion question;
    private ManuscriptQcError error;

    @BeforeEach
    void setUp() throws Exception {
        service = new QuestionQcService(qc, mock(ManuscriptQcErrorRepository.class), questions, batches,
                mock(TransactionLogRepository.class), log, JsonMapper.builder().build());
        question = new ExtractedQuestion();
        setId(question, "id", UUID.randomUUID());
        question.setQuestionNumber("1");
        question.setQuestion("When children's self confidence is reduced, which emotion arises ?");
        question.setOptions(new ArrayList<>(List.of("Anger", "Anxiety or fear", "Assigning Rank to Students")));
        when(questions.findById(question.getId())).thenReturn(Optional.of(question));
        when(batches.findTopByTransactionIdOrderByTransferredAtDesc("T1")).thenReturn(Optional.empty());

        error = new ManuscriptQcError();
        setId(error, "errorId", UUID.randomUUID());
        error.setTransactionId("T1");
        error.setQuestionId(question.getId());
        error.setStatus("FIXED");
        when(qc.updateError(any(), any(), any(), any())).thenReturn(error);
    }

    private static void setId(Object entity, String field, UUID id) throws Exception {
        Field f = entity.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(entity, id);
    }

    @Test
    void editQuestionRewritesTheOptionsAsTyped() {
        // 6072 Q16 (Hindi): options misread as other scripts — retyped in Question QC.
        com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractionRecord record =
                new com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractionRecord();
        record.setTransactionId("T1");
        question.setExtractionRecord(record);
        question.setOptions(new ArrayList<>(List.of("ट्री", "교", "Τη")));

        service.editQuestion(question.getId(), question.getQuestion(), List.of("IV", " V ", "VI"), "priya");

        assertEquals(List.of("IV", "V", "VI"), question.getOptions());
        verify(log).record(eq("ExtractedQuestion"), eq(question.getId()), eq("EDIT"), any(), any(), eq("priya"));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> service.editQuestion(question.getId(), "Text", List.of("IV", "V"), "priya"), "same number of options");
        when(batches.findTopByTransactionIdOrderByTransferredAtDesc("T1"))
                .thenReturn(Optional.of(new com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentBatch()));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class,
                () -> service.editQuestion(question.getId(), "Text", List.of("A", "B", "C"), "priya"), "locked after transfer");
    }

    @Test
    void writesTheCorrectionIntoTheQuestionStem() {
        error.setDetectedText("self confidence");
        error.setSuggestedCorrection("self-confidence");

        QuestionQcService.ReviewResult result = service.review(error.getErrorId(), "FIXED", null, true, "priya");

        assertEquals("question", result.appliedTo());
        assertEquals("When children's self-confidence is reduced, which emotion arises ?", question.getQuestion());
        verify(log).record(eq("ExtractedQuestion"), eq(question.getId()), eq("EDIT"), any(), any(), eq("priya"));
        // The screen updates just this question from the result instead of reloading the paper.
        assertEquals(question.getId(), result.question().id());
        assertEquals(question.getQuestion(), result.question().question());
        assertEquals(question.getOptions(), result.question().options());
    }

    @Test
    void writesTheCorrectionIntoAnOption() {
        error.setDetectedText("Assigning Rank to Students");
        error.setSuggestedCorrection("Assign rank to students");

        QuestionQcService.ReviewResult result = service.review(error.getErrorId(), "FIXED", null, true, "priya");

        assertEquals("option C", result.appliedTo());
        assertEquals("Assign rank to students", question.getOptions().get(2));
    }

    @Test
    void leavesTheQuestionWhenTheTextIsNotFound() {
        error.setDetectedText("(B) Anxiety or fear · (D) Shyness");
        error.setSuggestedCorrection("x");

        QuestionQcService.ReviewResult result = service.review(error.getErrorId(), "FIXED", null, true, "priya");

        assertNull(result.appliedTo());
        assertTrue(result.applyNote().contains("not found word for word"), result.applyNote());
        verify(questions, never()).save(any());
    }

    @Test
    void neverChangesTheQuestionAfterTransfer() {
        error.setDetectedText("self confidence");
        error.setSuggestedCorrection("self-confidence");
        when(batches.findTopByTransactionIdOrderByTransferredAtDesc("T1")).thenReturn(Optional.of(new MasterContentBatch()));

        QuestionQcService.ReviewResult result = service.review(error.getErrorId(), "FIXED", null, true, "priya");

        assertNull(result.appliedTo());
        assertTrue(result.applyNote().contains("Master Content"));
    }

    @Test
    void onlyAppliesWhenAskedAndFixed() {
        error.setDetectedText("self confidence");
        error.setSuggestedCorrection("self-confidence");
        error.setStatus("IN_REVIEW");

        QuestionQcService.ReviewResult result = service.review(error.getErrorId(), "IN_REVIEW", null, true, "priya");

        assertNull(result.appliedTo());
        assertNull(result.applyNote());
        assertTrue(question.getQuestion().contains("self confidence"));
    }

    @Test
    void replacesTheLabelledOptionWithTheCorrection() {
        error.setDetectedText("Option C: Assigning Rank to Students");
        error.setSuggestedCorrection("Assign rank to students");

        QuestionQcService.ReviewResult result = service.review(error.getErrorId(), "FIXED", null, true, "priya");

        assertEquals("option C", result.appliedTo());
        assertEquals("Assign rank to students", question.getOptions().get(2));
    }

    @Test
    void replacesTheLabelledQuestionWithTheCorrection() {
        error.setDetectedText("Question: When children's self confidence is reduced, which emotion arises ?");
        error.setSuggestedCorrection("When children's self-confidence is reduced, which emotion arises?");

        QuestionQcService.ReviewResult result = service.review(error.getErrorId(), "FIXED", null, true, "priya");

        assertEquals("question", result.appliedTo());
        assertEquals("When children's self-confidence is reduced, which emotion arises?", question.getQuestion());
    }

    @Test
    void leavesALabelledPartThatChangedSinceTheCheck() {
        error.setDetectedText("Question: an older wording of the question");
        error.setSuggestedCorrection("x");

        QuestionQcService.ReviewResult result = service.review(error.getErrorId(), "FIXED", null, true, "priya");

        assertNull(result.appliedTo());
        assertTrue(result.applyNote().contains("has changed since the error check"), result.applyNote());
    }
}
