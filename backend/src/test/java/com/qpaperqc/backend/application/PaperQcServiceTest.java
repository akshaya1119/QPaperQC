package com.qpaperqc.backend.application;

import com.qpaperqc.backend.application.extraction.QuestionExtractionService;
import com.qpaperqc.backend.application.qc.NumberOfQuestionsProcessor;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractionRecord;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ExtractionRecordRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.MasterContentBatchRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.PaperConfigMasterRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaperQcServiceTest {

    private final QuestionExtractionService extraction = mock(QuestionExtractionService.class);
    private final ExtractionRecordRepository records = mock(ExtractionRecordRepository.class);
    private final ManuscriptProcessingTransactionRepository transactions = mock(ManuscriptProcessingTransactionRepository.class);
    private final MasterContentBatchRepository batches = mock(MasterContentBatchRepository.class);
    private final TransactionLogService log = mock(TransactionLogService.class);
    private com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcErrorRepository qcErrors;
    private PaperQcService service;
    private ExtractionRecord record;

    @BeforeEach
    void setUp() throws Exception {
        qcErrors = mock(com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcErrorRepository.class);
        service = new PaperQcService(extraction, records, transactions, batches, mock(PaperConfigMasterRepository.class),
                new NumberOfQuestionsProcessor(), log,
                mock(com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcRunRepository.class),
                qcErrors, mock(com.qpaperqc.backend.infrastructure.persistence.tenant.repository.SubjectMasterRepository.class));
        ManuscriptProcessingTransaction transaction = new ManuscriptProcessingTransaction();
        transaction.setTransactionId("T1");
        transaction.setLanguage("ENGLISH");
        when(transactions.findById("T1")).thenReturn(Optional.of(transaction));
        when(batches.findTopByTransactionIdOrderByTransferredAtDesc("T1")).thenReturn(Optional.empty());

        record = new ExtractionRecord();
        setId(record, UUID.randomUUID());
        int seq = 0;
        for (String n : List.of("34", "35", "37")) {
            ExtractedQuestion q = new ExtractedQuestion();
            setId(q, UUID.randomUUID());
            q.setSequenceIndex(seq++);
            q.setQuestionNumber(n);
            q.setLanguage("ENGLISH");
            q.setQuestion("Question " + n);
            q.setOptions(new java.util.ArrayList<>(List.of("a", "b", "c", "d")));
            q.setOptionLabels(new java.util.ArrayList<>(List.of("A", "B", "C", "D")));
            q.setPageNumber(13);
            q.setPrintColumn("RIGHT");
            if (!n.equals("34")) {
                q.setGroupNumber(2);
            }
            record.addQuestion(q);
        }
        record.setReviewNotes("Question number 36 was not found.\nQ12 may have been translated — check it.");
        when(extraction.getLatestExtractionRecord("T1")).thenReturn(record);
        when(records.findById(record.getId())).thenReturn(Optional.of(record));
    }

    private static void setId(Object entity, UUID id) throws Exception {
        Field field = entity.getClass().getDeclaredField("id");
        field.setAccessible(true);
        field.set(entity, id);
    }

    private static PaperQcService.NewQuestion q36() {
        return new PaperQcService.NewQuestion("36", null, null, null, null, "Which punctuation mark … ?",
                List.of("Semicolon", "Colon", " ", "Apostrophe"), "C");
    }

    @Test
    void insertsAfterTheAnchorAndRenumbersThePaper() {
        UUID q35 = record.getQuestions().get(1).getId();

        service.insert("T1", List.of(new PaperQcService.Insertion(q35, PaperQcService.AFTER, List.of(q36()))), "alice");

        List<ExtractedQuestion> questions = record.getQuestions();
        assertEquals(List.of("34", "35", "36", "37"), questions.stream().map(ExtractedQuestion::getQuestionNumber).toList());
        assertEquals(List.of(0, 1, 2, 3), questions.stream().map(ExtractedQuestion::getSequenceIndex).toList());
        ExtractedQuestion added = questions.get(2);
        assertEquals("ENGLISH", added.getLanguage());       // from the anchor
        assertEquals(13, added.getPageNumber());
        assertEquals("RIGHT", added.getPrintColumn());
        assertEquals(List.of("Semicolon", "Colon", "Apostrophe"), added.getOptions()); // blank option dropped
        assertEquals(List.of("A", "B", "C"), added.getOptionLabels());
        assertEquals(2, added.getGroupNumber());              // between two questions of group 2
        assertEquals(4, record.getQuestionCount());
        // The "not found" note is gone; the note the checks didn't produce is kept.
        assertEquals("Q12 may have been translated — check it.", record.getReviewNotes());
        verify(log).record(eq("PaperQc"), eq("T1"), eq("ADD"), any(), any(), eq("alice"));
    }

    @Test
    void insertBeforeOutsideAGroupJoinsNoGroup() {
        UUID q34 = record.getQuestions().get(0).getId();

        service.insert("T1", List.of(new PaperQcService.Insertion(q34, PaperQcService.BEFORE,
                List.of(new PaperQcService.NewQuestion("33", null, null, null, null, "Text", List.of("x", "y"), null)))), "alice");

        assertEquals("33", record.getQuestions().get(0).getQuestionNumber());
        assertNull(record.getQuestions().get(0).getGroupNumber());
    }

    @Test
    void refusesOnceQuestionQcHasStarted() {
        transactions.findById("T1").orElseThrow().setQuestionQcStartedAt(java.time.OffsetDateTime.now());
        UUID q35 = record.getQuestions().get(1).getId();

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> service.insert("T1",
                List.of(new PaperQcService.Insertion(q35, PaperQcService.AFTER, List.of(q36()))), "alice"));
        assertTrue(e.getMessage().contains("Question QC has started"), e.getMessage());
    }

    @Test
    void refusesAfterTransferToMasterContent() {
        when(batches.findTopByTransactionIdOrderByTransferredAtDesc("T1"))
                .thenReturn(Optional.of(new com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentBatch()));
        UUID q35 = record.getQuestions().get(1).getId();

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> service.insert("T1",
                List.of(new PaperQcService.Insertion(q35, PaperQcService.AFTER, List.of(q36()))), "alice"));
        assertTrue(e.getMessage().contains("Master Content"));
    }

    @Test
    void needsTwoOptions() {
        UUID q35 = record.getQuestions().get(1).getId();
        assertThrows(IllegalArgumentException.class, () -> service.insert("T1", List.of(new PaperQcService.Insertion(q35,
                PaperQcService.AFTER, List.of(new PaperQcService.NewQuestion("36", null, null, null, null, "Text",
                        List.of("only one"), null)))), "alice"));
    }

    @Test
    void deleteRemovesTheQuestionAndItsErrorsAndRenumbersTheOrder() {
        ExtractedQuestion q35 = record.getQuestions().get(1);

        service.delete("T1", List.of(q35.getId()), "admin");

        assertThat(record.getQuestions()).extracting(ExtractedQuestion::getQuestionNumber).containsExactly("34", "37");
        assertThat(record.getQuestions()).extracting(ExtractedQuestion::getSequenceIndex).containsExactly(0, 1);
        assertThat(record.getQuestionCount()).isEqualTo(2);
        verify(qcErrors).deleteByQuestionId(q35.getId());
        verify(qcErrors).clearRelatedQuestion(q35.getId());
        verify(log).record(eq("PaperQc"), eq("T1"), eq("DELETE"), any(), eq(null), eq("admin"));
    }

    @Test
    void editRewritesTextAndOptionsIncludingTheirNumber() {
        ExtractedQuestion q34 = record.getQuestions().get(0);

        service.edit("T1", q34.getId(), "  New text  ", List.of("one", " ", "two", "three", "four", "five"), "admin");

        assertThat(q34.getQuestion()).isEqualTo("New text");
        assertThat(q34.getOptions()).containsExactly("one", "two", "three", "four", "five");
        assertThat(q34.getOptionLabels()).isEmpty(); // more options than printed labels: default lettering

        service.edit("T1", q34.getId(), "Again", List.of("x", "y", "z"), "admin");
        assertThat(q34.getOptionLabels()).isEmpty();
    }

    @Test
    void editKeepsPrintedLabelsWhenOptionsDoNotGrow() {
        ExtractedQuestion q37 = record.getQuestions().get(2);
        service.edit("T1", q37.getId(), "Q", List.of("p", "q", "r"), "admin");
        assertThat(q37.getOptionLabels()).containsExactly("A", "B", "C");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.edit("T1", q37.getId(), "Q", List.of("only"), "admin"))
                .hasMessageContaining("at least two options");
    }
}
