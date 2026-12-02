package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcRun;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ExtractedQuestionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcErrorRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcRunRepository;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class QcOrderServiceTest {

    private final PaperQcService paperQc = mock(PaperQcService.class);
    private final ManuscriptQcRunRepository runs = mock(ManuscriptQcRunRepository.class);
    private final ManuscriptProcessingTransactionRepository transactions = mock(ManuscriptProcessingTransactionRepository.class);
    private final QcOrderService service = new QcOrderService(paperQc, runs, transactions,
            mock(ManuscriptQcErrorRepository.class), mock(ExtractedQuestionRepository.class), new QcLockService());

    private void given(Integer toFix, OffsetDateTime lastRun, OffsetDateTime paperChanged) {
        when(paperQc.missingCount("PM-1")).thenReturn(toFix);
        ManuscriptQcRun run = mock(ManuscriptQcRun.class);
        when(run.getExecutedAt()).thenReturn(lastRun);
        when(runs.findTopByTransactionIdOrderByExecutedAtDesc("PM-1")).thenReturn(lastRun == null ? Optional.empty() : Optional.of(run));
        ManuscriptProcessingTransaction transaction = new ManuscriptProcessingTransaction();
        transaction.setPaperQcChangedAt(paperChanged);
        when(transactions.findById("PM-1")).thenReturn(Optional.of(transaction));
    }

    private static final OffsetDateTime TEN = OffsetDateTime.parse("2026-10-29T10:00:00+05:30");
    private static final OffsetDateTime NOON = OffsetDateTime.parse("2026-10-29T12:00:00+05:30");

    @Test
    void paperQcMustBeCompleteFirst() {
        given(2, TEN, null);
        QcOrderService.Gate gate = service.questionQc("PM-1");
        assertThat(gate.allowed()).isFalse();
        assertThat(gate.reason()).startsWith("Finish Paper QC first — 2 questions still to fix");
        assertThatThrownBy(() -> service.requireQuestionQc("PM-1")).isInstanceOf(IllegalStateException.class);
    }

    /** 6015-style: Q73–74 added in Paper QC at noon, after the error check at ten. */
    @Test
    void questionsAddedAfterTheLastErrorCheckNeedAnotherRun() {
        given(0, TEN, NOON);
        QcOrderService.Gate gate = service.questionQc("PM-1");
        assertThat(gate.allowed()).isFalse();
        assertThat(gate.reason()).contains("29 Oct, 12:00").contains("29 Oct, 10:00").contains("Run Error Processing again");
    }

    @Test
    void allowedOnceTheNumberingIsCompleteAndCheckedAfterTheLastChange() {
        given(0, NOON, TEN);
        assertThat(service.questionQc("PM-1").allowed()).isTrue();
        given(0, TEN, null);
        assertThat(service.questionQc("PM-1").allowed()).isTrue();
    }

    @Test
    void noErrorCheckYet() {
        given(0, null, null);
        assertThat(service.questionQc("PM-1").reason()).startsWith("Run Error Processing first");
    }
}
