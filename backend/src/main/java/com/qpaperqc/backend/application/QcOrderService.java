package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcRun;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ExtractedQuestionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcErrorRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcRunRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/**
 * The order of Manuscript QC: Error Processing (a first run puts the manuscript on Manuscript QC) →
 * Paper QC until the numbering is complete → Error Processing again if Paper QC added or renumbered
 * questions after the last run (so they are checked too) → Question QC. Question QC is refused until
 * those are done; the screens show the reason, and the server enforces it on every Question QC change.
 * Every change is also refused while someone else has the manuscript open ({@link QcLockService}).
 */
@Service
public class QcOrderService {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM, HH:mm");
    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");

    private final PaperQcService paperQcService;
    private final ManuscriptQcRunRepository runRepository;
    private final ManuscriptProcessingTransactionRepository transactionRepository;
    private final ManuscriptQcErrorRepository errorRepository;
    private final ExtractedQuestionRepository questionRepository;
    private final QcLockService qcLockService;

    public QcOrderService(PaperQcService paperQcService, ManuscriptQcRunRepository runRepository,
                          ManuscriptProcessingTransactionRepository transactionRepository,
                          ManuscriptQcErrorRepository errorRepository, ExtractedQuestionRepository questionRepository,
                          QcLockService qcLockService) {
        this.paperQcService = paperQcService;
        this.runRepository = runRepository;
        this.transactionRepository = transactionRepository;
        this.errorRepository = errorRepository;
        this.questionRepository = questionRepository;
        this.qcLockService = qcLockService;
    }

    /** {@code reason} is null when Question QC may go ahead; {@code toFix} is Paper QC's count of
     * missing/misread questions (null if nothing was extracted). */
    public record Gate(boolean allowed, String reason, Integer toFix) {
    }

    @Transactional(readOnly = true)
    public Gate questionQc(String transactionId) {
        Integer toFix = paperQcService.missingCount(transactionId);
        if (toFix != null && toFix > 0) {
            return new Gate(false, "Finish Paper QC first — " + toFix + " question" + (toFix == 1 ? "" : "s")
                    + " still to fix (missing or misread numbers). Question QC opens once the numbering is complete.", toFix);
        }
        Optional<ManuscriptQcRun> latestRun = runRepository.findTopByTransactionIdOrderByExecutedAtDesc(transactionId);
        if (latestRun.isEmpty()) {
            return new Gate(false, "Run Error Processing first — Question QC works through the errors it finds.", toFix);
        }
        OffsetDateTime changed = transactionRepository.findById(transactionId)
                .map(ManuscriptProcessingTransaction::getPaperQcChangedAt).orElse(null);
        OffsetDateTime checked = latestRun.get().getExecutedAt();
        if (changed != null && checked != null && checked.isBefore(changed)) {
            return new Gate(false, "Paper QC changed the paper (questions, numbers or subject) or was unlocked on "
                    + format(changed) + ", after the last error check (" + format(checked) + "). Run Error Processing "
                    + "again — all rules after an unlock or a question change; just \"Relevant Questions\" after a "
                    + "subject change — then do Question QC.", toFix);
        }
        return new Gate(true, null, toFix);
    }

    /** Throws (409) while Paper QC's language check still has questions to answer — the language
     * rules would otherwise run on labels nobody has confirmed. */
    public void requireLanguageCheckAnswered(String transactionId) {
        int pending = paperQcService.pendingLanguageChecks(transactionId);
        if (pending > 0) {
            throw new IllegalStateException("Answer the language check in Paper QC first — " + pending + " question"
                    + (pending == 1 ? " is" : "s are") + " written in a different script from their language label.");
        }
    }

    /** Throws (409) with the reason when Question QC isn't allowed yet. */
    public void requireQuestionQc(String transactionId) {
        requireNotOpenElsewhere(transactionId);
        Gate gate = questionQc(transactionId);
        if (!gate.allowed()) {
            throw new IllegalStateException(gate.reason());
        }
    }

    /** For a Question QC action on one error. */
    @Transactional(readOnly = true)
    public void requireQuestionQcForError(java.util.UUID errorId) {
        errorRepository.findById(errorId).ifPresent(error -> requireQuestionQc(error.getTransactionId()));
    }

    /** For Question QC's "Edit question". */
    @Transactional(readOnly = true)
    public void requireQuestionQcForQuestion(java.util.UUID questionId) {
        questionRepository.findById(questionId)
                .ifPresent(question -> requireQuestionQc(question.getExtractionRecord().getTransactionId()));
    }

    /**
     * Records the first Question QC change on a manuscript (an error reviewed or a question edited).
     * Paper QC is read-only from then on, unless an Administrator unlocks it — see {@link PaperQcService#unlock}.
     */
    @Transactional
    public void markQuestionQcStarted(String transactionId) {
        transactionRepository.findById(transactionId).ifPresent(transaction -> {
            if (transaction.getQuestionQcStartedAt() == null) {
                transaction.setQuestionQcStartedAt(OffsetDateTime.now());
                transactionRepository.save(transaction);
            }
        });
    }

    @Transactional
    public void markQuestionQcStartedForError(java.util.UUID errorId) {
        errorRepository.findById(errorId).ifPresent(error -> markQuestionQcStarted(error.getTransactionId()));
    }

    @Transactional
    public void markQuestionQcStartedForQuestion(java.util.UUID questionId) {
        questionRepository.findById(questionId)
                .ifPresent(question -> markQuestionQcStarted(question.getExtractionRecord().getTransactionId()));
    }

    /** Throws (409) while another person has this manuscript open in Paper QC or Question QC. */
    public void requireNotOpenElsewhere(String transactionId) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null) {
            qcLockService.requireNotHeldByOther(transactionId, auth.getName());
        }
    }

    private static String format(OffsetDateTime time) {
        return time.atZoneSameInstant(INDIA).format(WHEN);
    }
}
