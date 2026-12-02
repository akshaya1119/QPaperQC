package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcError;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcRun;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcErrorRepository;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AcceptAllSuggestionsServiceTest {

    @Test
    void closesOpenErrorsWritingSuggestionsAndSkipsClosedOnes() {
        ManuscriptQcService qc = mock(ManuscriptQcService.class);
        ManuscriptQcErrorRepository errors = mock(ManuscriptQcErrorRepository.class);
        QuestionQcService review = mock(QuestionQcService.class);
        ManuscriptQcRun run = mock(ManuscriptQcRun.class);
        UUID runId = UUID.randomUUID();
        when(run.getRunId()).thenReturn(runId);
        when(qc.findLatestRun("PM-1")).thenReturn(Optional.of(run));

        ManuscriptQcError withSuggestion = error("1", "OPEN", "fixed text");
        ManuscriptQcError stale = error("2", "IN_REVIEW", "other text");
        ManuscriptQcError noSuggestion = error("3", "OPEN", null);
        ManuscriptQcError alreadyFixed = error("4", "FIXED", "x");
        when(errors.findCurrentAsOfRun(runId)).thenReturn(List.of(withSuggestion, stale, noSuggestion, alreadyFixed));
        when(review.review(any(), eq("FIXED"), isNull(), eq(true), anyString()))
                .thenReturn(new QuestionQcService.ReviewResult(withSuggestion, "question", null))
                .thenReturn(new QuestionQcService.ReviewResult(stale, null, "The question of Q2 has changed"));
        when(review.review(any(), eq("FIXED"), isNull(), eq(false), anyString()))
                .thenReturn(new QuestionQcService.ReviewResult(noSuggestion, null, null));

        AcceptAllSuggestionsService.Result result = new AcceptAllSuggestionsService(qc, errors, review).acceptAll("PM-1", "admin");

        assertEquals(3, result.closed());
        assertEquals(1, result.written());
        assertEquals(1, result.notWritten());
        assertEquals(0, result.failed());
        assertEquals(List.of("Q2: The question of Q2 has changed"), result.notes());
        verify(review, times(3)).review(any(), eq("FIXED"), isNull(), any(Boolean.class), eq("admin"));
    }

    /** "Accept suggestions for N selected": only the ticked, still-open errors with a suggestion are
     * Fixed; no suggestion stays open; a correction that can't be written goes back to its status. */
    @Test
    void acceptSelectedFixesOnlyChosenOpenErrorsAndLeavesTheRestOpen() throws Exception {
        ManuscriptQcService qc = mock(ManuscriptQcService.class);
        ManuscriptQcErrorRepository errors = mock(ManuscriptQcErrorRepository.class);
        QuestionQcService review = mock(QuestionQcService.class);
        ManuscriptQcRun run = mock(ManuscriptQcRun.class);
        UUID runId = UUID.randomUUID();
        when(run.getRunId()).thenReturn(runId);
        when(qc.findLatestRun("PM-1")).thenReturn(Optional.of(run));

        ManuscriptQcError written = withId(error("1", "OPEN", "fixed text"));
        ManuscriptQcError cannotWrite = withId(error("2", "IN_REVIEW", "other text"));
        ManuscriptQcError noSuggestion = withId(error("3", "OPEN", null));
        ManuscriptQcError alreadyClosed = withId(error("4", "NOT_AN_ERROR", "x"));
        ManuscriptQcError notChosen = withId(error("5", "OPEN", "y"));
        when(errors.findCurrentAsOfRun(runId)).thenReturn(List.of(written, cannotWrite, noSuggestion, alreadyClosed, notChosen));
        when(review.review(eq(written.getErrorId()), eq("FIXED"), isNull(), eq(true), anyString()))
                .thenReturn(new QuestionQcService.ReviewResult(written, "question", null));
        when(review.review(eq(cannotWrite.getErrorId()), eq("FIXED"), isNull(), eq(true), anyString()))
                .thenReturn(new QuestionQcService.ReviewResult(cannotWrite, null, "The question of Q2 has changed"));

        AcceptAllSuggestionsService.SelectedResult result = new AcceptAllSuggestionsService(qc, errors, review).acceptSelected(
                "PM-1", List.of(written.getErrorId(), cannotWrite.getErrorId(), noSuggestion.getErrorId(), alreadyClosed.getErrorId()),
                "operator1");

        assertEquals(1, result.fixed());
        assertEquals(1, result.noSuggestion());
        assertEquals(1, result.notWritten());
        assertEquals(1, result.skipped());
        assertEquals(List.of("Q2: The question of Q2 has changed"), result.notes());
        verify(qc).updateError(cannotWrite.getErrorId(), "IN_REVIEW", null, "operator1"); // put back
        verify(review, times(2)).review(any(), any(), any(), any(Boolean.class), anyString());
    }

    private static ManuscriptQcError withId(ManuscriptQcError error) throws Exception {
        java.lang.reflect.Field id = ManuscriptQcError.class.getDeclaredField("errorId");
        id.setAccessible(true);
        id.set(error, UUID.randomUUID());
        return error;
    }

    private static ManuscriptQcError error(String number, String status, String suggestion) {
        ManuscriptQcError e = new ManuscriptQcError();
        e.setQuestionNumber(number);
        e.setStatus(status);
        e.setSuggestedCorrection(suggestion);
        return e;
    }
}
