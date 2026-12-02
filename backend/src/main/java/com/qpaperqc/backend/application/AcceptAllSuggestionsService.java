package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcError;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcErrorRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * TEMPORARY (testing aid — lets a manuscript reach Master Content quickly to test IDML export):
 * Question QC's "Accept all suggestions". Every open error currently shown for the manuscript is
 * marked Fixed, writing its suggested correction into the question where it has one — exactly as
 * clicking Fixed with "Also change the question text" on each error. Errors without a suggestion
 * are closed without changing anything. Each error goes through {@link QuestionQcService#review}
 * on its own (its own transaction), so one failure does not stop or undo the rest.
 */
@Service
public class AcceptAllSuggestionsService {

    private static final Logger log = LoggerFactory.getLogger(AcceptAllSuggestionsService.class);
    private static final int MAX_NOTES = 20;

    /** Errors closed, corrections written into questions, corrections that could not be written
     * (e.g. the text had already been changed by an earlier correction), and errors that failed. */
    public record Result(int closed, int written, int notWritten, int failed, List<String> notes) {
    }

    private final ManuscriptQcService manuscriptQcService;
    private final ManuscriptQcErrorRepository errorRepository;
    private final QuestionQcService questionQcService;

    public AcceptAllSuggestionsService(ManuscriptQcService manuscriptQcService, ManuscriptQcErrorRepository errorRepository,
                                       QuestionQcService questionQcService) {
        this.manuscriptQcService = manuscriptQcService;
        this.errorRepository = errorRepository;
        this.questionQcService = questionQcService;
    }

    /** Question QC's "Accept suggestions for N selected": {@code fixed} errors closed with their
     * corrections written in; {@code noSuggestion} left open (nothing to write); {@code notWritten}
     * left open because the correction could not be written (e.g. the text changed since the check);
     * {@code skipped} already Fixed / Not an error. */
    public record SelectedResult(int fixed, int noSuggestion, int notWritten, int skipped, int failed, List<String> notes) {
    }

    /**
     * Accepts the suggested corrections of the chosen errors of the latest error check: each Open or
     * In-review error with a suggestion is marked Fixed and its correction written into the question
     * (as Fixed with "Also change the question text"). Errors without a suggestion stay open; one whose
     * correction can't be written is put back to its earlier status rather than closed unchanged.
     */
    public SelectedResult acceptSelected(String transactionId, java.util.Collection<UUID> errorIds, String actorUsername) {
        if (errorIds == null || errorIds.isEmpty()) {
            throw new IllegalArgumentException("Select at least one error.");
        }
        java.util.Set<UUID> chosen = new java.util.HashSet<>(errorIds);
        UUID runId = manuscriptQcService.findLatestRun(transactionId)
                .orElseThrow(() -> new NoSuchElementException("No error check has been run for " + transactionId))
                .getRunId();
        int fixed = 0;
        int noSuggestion = 0;
        int notWritten = 0;
        int skipped = 0;
        int failed = 0;
        List<String> notes = new ArrayList<>();
        for (ManuscriptQcError error : errorRepository.findCurrentAsOfRun(runId)) {
            if (!chosen.contains(error.getErrorId())) {
                continue;
            }
            if (ManuscriptQcService.isClosed(error.getStatus())) {
                skipped++;
                continue;
            }
            String label = error.getQuestionNumber() == null ? "" : "Q" + error.getQuestionNumber() + ": ";
            if (error.getSuggestedCorrection() == null || error.getSuggestedCorrection().isBlank()) {
                noSuggestion++;
                continue;
            }
            String earlierStatus = error.getStatus();
            try {
                QuestionQcService.ReviewResult result = questionQcService.review(
                        error.getErrorId(), QuestionQcService.FIXED, null, true, actorUsername);
                if (result.appliedTo() != null) {
                    fixed++;
                } else {
                    // Not written — keep it open for a person rather than "Fixed" with the text unchanged.
                    manuscriptQcService.updateError(error.getErrorId(), earlierStatus, null, actorUsername);
                    notWritten++;
                    if (notes.size() < MAX_NOTES) {
                        notes.add(label + (result.applyNote() != null ? result.applyNote() : "the correction could not be written"));
                    }
                }
            } catch (RuntimeException e) {
                failed++;
                log.warn("Accept selected suggestions: error {} on {} failed", error.getErrorId(), transactionId, e);
            }
        }
        log.info("Accept selected suggestions on {} by {}: fixed={}, noSuggestion={}, notWritten={}, skipped={}, failed={}",
                transactionId, actorUsername, fixed, noSuggestion, notWritten, skipped, failed);
        return new SelectedResult(fixed, noSuggestion, notWritten, skipped, failed, notes);
    }

    public Result acceptAll(String transactionId, String actorUsername) {
        UUID runId = manuscriptQcService.findLatestRun(transactionId)
                .orElseThrow(() -> new NoSuchElementException("No error check has been run for " + transactionId))
                .getRunId();
        int closed = 0;
        int written = 0;
        int notWritten = 0;
        int failed = 0;
        List<String> notes = new ArrayList<>();
        for (ManuscriptQcError error : errorRepository.findCurrentAsOfRun(runId)) {
            if (ManuscriptQcService.isClosed(error.getStatus())) {
                continue;
            }
            boolean hasSuggestion = error.getSuggestedCorrection() != null && !error.getSuggestedCorrection().isBlank();
            try {
                QuestionQcService.ReviewResult result = questionQcService.review(
                        error.getErrorId(), QuestionQcService.FIXED, null, hasSuggestion, actorUsername);
                closed++;
                if (result.appliedTo() != null) {
                    written++;
                } else if (hasSuggestion) {
                    notWritten++;
                    if (result.applyNote() != null && notes.size() < MAX_NOTES) {
                        notes.add((error.getQuestionNumber() == null ? "" : "Q" + error.getQuestionNumber() + ": ")
                                + result.applyNote());
                    }
                }
            } catch (RuntimeException e) {
                failed++;
                log.warn("Accept all suggestions: error {} on {} could not be closed", error.getErrorId(), transactionId, e);
            }
        }
        log.info("Accept all suggestions on {} by {}: closed={}, written={}, notWritten={}, failed={}",
                transactionId, actorUsername, closed, written, notWritten, failed);
        return new Result(closed, written, notWritten, failed, notes);
    }
}
