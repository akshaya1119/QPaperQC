package com.qpaperqc.backend.application;

import com.qpaperqc.backend.application.qc.NumberOfQuestionsProcessor;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcError;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcRun;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentBatch;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcErrorRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcRunRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.MasterContentBatchRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Transfers a manuscript to Master Content automatically once its review is complete — the same
 * whole-paper copy as the manual "Transfer to Master Content" screen, so questions that never had
 * an error go across too. Complete means:
 * <ol>
 *   <li>every question-level error of the latest error check is closed — Fixed, or Not an error
 *       for a false alarm (Question QC), and</li>
 *   <li>every paper-level error (Paper Type, a wrong subject, numbering…) is decided too — Fixed or
 *       Not an error — so the person is the final judge of it. "Number of Questions" is the exception:
 *       its count is checked live below. (6016.pdf went across with two open Paper Type errors that
 *       said its English half was missing.)</li>
 *   <li>the "Number of Questions" rule passes against that run's Paper Config (Paper QC).</li>
 * </ol>
 * Checked after each action that can complete it — a status change in Question QC, a save in Paper
 * QC. A transfer locks the manuscript, as a manual one does, so it happens once, not per question.
 */
@Service
public class AutoMasterTransferService {

    private static final Logger log = LoggerFactory.getLogger(AutoMasterTransferService.class);

    /** Where the manuscript stands: transferred (and when), or what is still to do. {@code editedQuestions}
     * — questions changed in Question QC since the last error check: when everything else is done the
     * person chooses to re-check them or finish, and the transfer waits for that choice. */
    public record Completion(boolean transferred, OffsetDateTime transferredAt, String transferredBy,
                             boolean transferredNow, int openErrors, Integer expectedQuestions,
                             String foundQuestions, boolean countPassed, List<String> remaining,
                             int editedQuestions) {
    }

    private final ManuscriptQcRunRepository runRepository;
    private final ManuscriptQcErrorRepository errorRepository;
    private final MasterContentBatchRepository batchRepository;
    private final PaperQcService paperQcService;
    private final MasterContentTransferService transferService;
    private final ManuscriptQcService manuscriptQcService;

    public AutoMasterTransferService(ManuscriptQcRunRepository runRepository, ManuscriptQcErrorRepository errorRepository,
                                     MasterContentBatchRepository batchRepository, PaperQcService paperQcService,
                                     MasterContentTransferService transferService,
                                     ManuscriptQcService manuscriptQcService) {
        this.runRepository = runRepository;
        this.errorRepository = errorRepository;
        this.batchRepository = batchRepository;
        this.paperQcService = paperQcService;
        this.transferService = transferService;
        this.manuscriptQcService = manuscriptQcService;
    }

    /** Where the manuscript stands, without transferring anything. */
    public Completion status(String transactionId) {
        try {
            return evaluate(transactionId, null);
        } catch (RuntimeException e) {
            log.warn("Could not work out Master Content readiness for {}: {}", transactionId, e.getMessage());
            return new Completion(false, null, null, false, 0, null, null, false,
                    List.of("Could not check readiness: " + e.getMessage()), 0);
        }
    }

    /** Transfers the manuscript if it has just become complete; never throws — a failed automatic
     * transfer must not undo the review action that triggered it. */
    public synchronized Completion transferIfComplete(String transactionId, String actorUsername) {
        try {
            return evaluate(transactionId, actorUsername);
        } catch (RuntimeException e) {
            log.error("Automatic Master Content transfer failed for {}", transactionId, e);
            Completion current = status(transactionId);
            List<String> remaining = new ArrayList<>(current.remaining());
            remaining.add("The automatic transfer failed — use Transfer to Master Content.");
            return new Completion(current.transferred(), current.transferredAt(), current.transferredBy(), false,
                    current.openErrors(), current.expectedQuestions(), current.foundQuestions(), current.countPassed(), remaining, 0);
        }
    }

    private Completion evaluate(String transactionId, String actorUsername) {
        Optional<MasterContentBatch> batch = batchRepository.findTopByTransactionIdOrderByTransferredAtDesc(transactionId);
        if (batch.isPresent()) {
            return new Completion(true, batch.get().getTransferredAt(), batch.get().getTransferredBy(), false,
                    0, null, null, true, List.of(), 0);
        }
        ManuscriptQcRun run = runRepository.findTopByTransactionIdOrderByExecutedAtDesc(transactionId).orElse(null);
        if (run == null || run.getPaperConfigId() == null) {
            return new Completion(false, null, null, false, 0, null, null, false,
                    List.of("Run Error Processing with a Paper Config selected."), 0);
        }
        int open = 0;
        int openPaperLevel = 0;
        for (ManuscriptQcError error : errorRepository.findCurrentAsOfRun(run.getRunId())) {
            if (ManuscriptQcService.isClosed(error.getStatus())) {
                continue;
            }
            if (error.getQuestionId() != null) {
                open++;
            } else if (!NumberOfQuestionsProcessor.RULE_NAME.equals(error.getRuleName())) {
                openPaperLevel++;
            }
        }
        PaperQcService.CountCheck count = paperQcService.checkCount(transactionId, run.getPaperConfigId());
        String found = count.found().values().stream().map(String::valueOf).reduce((a, b) -> a + " / " + b).orElse("0");

        List<String> remaining = new ArrayList<>();
        if (open > 0) {
            remaining.add(open + (open == 1 ? " error" : " errors") + " still to review in Question QC (Fixed or Not an error)");
        }
        if (openPaperLevel > 0) {
            remaining.add(openPaperLevel + (openPaperLevel == 1 ? " paper-level error" : " paper-level errors")
                    + " to decide at the top of Question QC (Fixed or Not an error)");
        }
        if (!count.passed()) {
            remaining.add("Number of Questions: " + found + " found, " + count.expected() + " expected — complete it in Paper QC");
        }
        int edited = remaining.isEmpty() ? manuscriptQcService.editedSinceChecked(transactionId).size() : 0;
        if (edited > 0) {
            remaining.add(edited + (edited == 1 ? " question was" : " questions were") + " edited in Question QC — "
                    + "re-check " + (edited == 1 ? "it" : "them") + ", or finish if you are confident");
        }
        if (!remaining.isEmpty() || actorUsername == null) {
            return new Completion(false, null, null, false, open, count.expected(), found, count.passed(), remaining, edited);
        }

        transferService.transfer(transactionId, actorUsername, true);
        MasterContentBatch saved = batchRepository.findTopByTransactionIdOrderByTransferredAtDesc(transactionId).orElseThrow();
        log.info("Manuscript {} transferred to Master Content automatically by {}", transactionId, actorUsername);
        return new Completion(true, saved.getTransferredAt(), saved.getTransferredBy(), true, 0, count.expected(), found,
                true, List.of(), 0);
    }
}
