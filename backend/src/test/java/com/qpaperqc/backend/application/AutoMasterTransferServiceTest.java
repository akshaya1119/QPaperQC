package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcError;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcRun;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentBatch;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcErrorRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcRunRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.MasterContentBatchRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AutoMasterTransferServiceTest {

    private final ManuscriptQcRunRepository runs = mock(ManuscriptQcRunRepository.class);
    private final ManuscriptQcErrorRepository errors = mock(ManuscriptQcErrorRepository.class);
    private final MasterContentBatchRepository batches = mock(MasterContentBatchRepository.class);
    private final PaperQcService paperQc = mock(PaperQcService.class);
    private final MasterContentTransferService transfer = mock(MasterContentTransferService.class);
    private final ManuscriptQcService manuscriptQc = mock(ManuscriptQcService.class);
    private AutoMasterTransferService service;
    private final UUID configId = UUID.randomUUID();
    private ManuscriptQcError questionError;
    private ManuscriptQcError paperType;

    @BeforeEach
    void setUp() throws Exception {
        service = new AutoMasterTransferService(runs, errors, batches, paperQc, transfer, manuscriptQc);
        ManuscriptQcRun run = new ManuscriptQcRun();
        Field id = ManuscriptQcRun.class.getDeclaredField("runId");
        id.setAccessible(true);
        id.set(run, UUID.randomUUID());
        run.setPaperConfigId(configId);
        when(runs.findTopByTransactionIdOrderByExecutedAtDesc("T1")).thenReturn(Optional.of(run));
        when(batches.findTopByTransactionIdOrderByTransferredAtDesc("T1")).thenReturn(Optional.empty());

        questionError = new ManuscriptQcError();
        questionError.setQuestionId(UUID.randomUUID());
        questionError.setStatus("OPEN");
        ManuscriptQcError paperLevel = new ManuscriptQcError(); // Number of Questions — checked live, Paper QC's job
        paperLevel.setRuleName("Number of Questions");
        paperLevel.setStatus("OPEN");
        paperType = new ManuscriptQcError();
        paperType.setRuleName("Paper Type");
        paperType.setStatus("NOT_AN_ERROR");
        when(errors.findCurrentAsOfRun(run.getRunId())).thenReturn(List.of(questionError, paperLevel, paperType));
        when(paperQc.checkCount("T1", configId)).thenReturn(new PaperQcService.CountCheck(true, 150, Map.of("ENGLISH", 150), List.of()));
    }

    @Test
    void waitsWhileAnErrorIsStillOpen() {
        AutoMasterTransferService.Completion c = service.transferIfComplete("T1", "priya");

        assertFalse(c.transferred());
        assertEquals(1, c.openErrors());
        verify(transfer, never()).transfer(anyString(), anyString(), anyBoolean());
    }

    @Test
    void waitsWhileQuestionsAreMissing() {
        questionError.setStatus("FIXED");
        when(paperQc.checkCount("T1", configId)).thenReturn(new PaperQcService.CountCheck(false, 150, Map.of("ENGLISH", 149), List.of("x")));

        AutoMasterTransferService.Completion c = service.transferIfComplete("T1", "priya");

        assertFalse(c.transferred());
        assertTrue(c.remaining().get(0).contains("Paper QC"), c.remaining().toString());
        verify(transfer, never()).transfer(anyString(), anyString(), anyBoolean());
    }

    @Test
    void transfersTheWholePaperOnceComplete() {
        questionError.setStatus("FIXED");
        MasterContentBatch saved = new MasterContentBatch();
        saved.setTransferredBy("priya");
        when(batches.findTopByTransactionIdOrderByTransferredAtDesc("T1")).thenReturn(Optional.empty(), Optional.of(saved));

        AutoMasterTransferService.Completion c = service.transferIfComplete("T1", "priya");

        assertTrue(c.transferred());
        assertTrue(c.transferredNow());
        verify(transfer).transfer("T1", "priya", true);
    }

    @Test
    void aFalseAlarmCountsAsDone() {
        questionError.setStatus("NOT_AN_ERROR");
        when(batches.findTopByTransactionIdOrderByTransferredAtDesc("T1")).thenReturn(Optional.empty(), Optional.of(new MasterContentBatch()));

        assertTrue(service.transferIfComplete("T1", "priya").transferred());
        verify(transfer).transfer("T1", "priya", true);
    }

    @Test
    void waitsForTheReCheckChoiceWhenQuestionsWereEditedInQuestionQc() {
        questionError.setStatus("FIXED");
        when(manuscriptQc.editedSinceChecked("T1")).thenReturn(List.of(
                new com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion(),
                new com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion()));

        AutoMasterTransferService.Completion c = service.transferIfComplete("T1", "priya");

        assertFalse(c.transferred());
        assertEquals(2, c.editedQuestions());
        assertTrue(c.remaining().get(0).contains("re-check them, or finish"), c.remaining().toString());
        verify(transfer, never()).transfer(anyString(), anyString(), anyBoolean());
    }

    /** 6016.pdf went to Master Content with two open Paper Type errors saying its English half was missing. */
    @Test
    void waitsUntilAPersonDecidesEachPaperLevelError() {
        questionError.setStatus("FIXED");
        paperType.setStatus("OPEN");

        AutoMasterTransferService.Completion c = service.transferIfComplete("T1", "priya");

        assertFalse(c.transferred());
        assertTrue(c.remaining().get(0).contains("1 paper-level error"), c.remaining().toString());
        verify(transfer, never()).transfer(anyString(), anyString(), anyBoolean());
    }

    @Test
    void neverTransfersTwice() {
        questionError.setStatus("FIXED");
        when(batches.findTopByTransactionIdOrderByTransferredAtDesc("T1")).thenReturn(Optional.of(new MasterContentBatch()));

        AutoMasterTransferService.Completion c = service.transferIfComplete("T1", "priya");

        assertTrue(c.transferred());
        assertFalse(c.transferredNow());
        verify(transfer, never()).transfer(anyString(), anyString(), anyBoolean());
    }

    @Test
    void statusNeverTransfers() {
        questionError.setStatus("FIXED");

        AutoMasterTransferService.Completion c = service.status("T1");

        assertFalse(c.transferred());
        assertTrue(c.remaining().isEmpty());
        verify(transfer, never()).transfer(anyString(), anyString(), anyBoolean());
    }
}
