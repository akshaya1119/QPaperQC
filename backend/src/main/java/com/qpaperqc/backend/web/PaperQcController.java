package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.AutoMasterTransferService;
import com.qpaperqc.backend.application.ManuscriptQcService;
import com.qpaperqc.backend.application.PaperQcService;
import com.qpaperqc.backend.application.QcLockService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcRun;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ProgramMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.SubjectMasterRepository;
import com.qpaperqc.backend.web.dto.PaperQcCountResponse;
import com.qpaperqc.backend.web.dto.PaperQcInsertRequest;
import com.qpaperqc.backend.web.dto.PaperQcRenumberRequest;
import com.qpaperqc.backend.web.dto.PaperQcResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * Paper QC — the paper-level half of Manuscript QC: is every question there? Same roles as the
 * rest of Manuscript QC.
 */
@RestController
@RequestMapping("/api/v1/tenant/paper-qc")
@PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
public class PaperQcController {

    private final PaperQcService paperQcService;
    private final ManuscriptQcService manuscriptQcService;
    private final ProgramMasterRepository programMasterRepository;
    private final SubjectMasterRepository subjectMasterRepository;
    private final AutoMasterTransferService autoMasterTransferService;
    private final QcLockService qcLockService;

    public PaperQcController(PaperQcService paperQcService, ManuscriptQcService manuscriptQcService,
                             ProgramMasterRepository programMasterRepository,
                             SubjectMasterRepository subjectMasterRepository,
                             AutoMasterTransferService autoMasterTransferService, QcLockService qcLockService) {
        this.paperQcService = paperQcService;
        this.manuscriptQcService = manuscriptQcService;
        this.programMasterRepository = programMasterRepository;
        this.subjectMasterRepository = subjectMasterRepository;
        this.autoMasterTransferService = autoMasterTransferService;
        this.qcLockService = qcLockService;
    }

    @GetMapping("/{transactionId}")
    public PaperQcResponse get(@PathVariable String transactionId) {
        PaperQcService.PaperView view = paperQcService.load(transactionId);
        ManuscriptProcessingTransaction t = view.transaction();
        List<ExtractedQuestion> questions = view.record().getQuestions();
        List<PaperQcResponse.Gap> gaps = view.gaps().stream().map(g -> {
            ExtractedQuestion anchor = questions.get(g.anchorIndex());
            return new PaperQcResponse.Gap(g.fromNumber(), g.toNumber(), anchor.getId(),
                    g.before() ? PaperQcService.BEFORE : PaperQcService.AFTER, g.language(), g.layout(),
                    anchor.getPageNumber(), anchor.getPrintColumn());
        }).toList();
        String reviewNotes = view.record().getReviewNotes();
        return new PaperQcResponse(
                t.getTransactionId(), t.getOriginalFileName(),
                programMasterRepository.findById(t.getProgramId()).map(p -> p.getProgramName()).orElse(null),
                subjectMasterRepository.findById(t.getSubjectId()).map(s -> s.getSubjectName()).orElse(null),
                t.getCode(), t.getSubjectId(), t.getLanguage(), view.locked(), view.missingCount(), view.foundCounts(),
                manuscriptQcService.findLatestRun(transactionId).map(ManuscriptQcRun::getPaperConfigId).orElse(null),
                questions.stream().map(PaperQcController::toQuestion).toList(), gaps,
                reviewNotes == null ? List.of() : List.of(reviewNotes.split("\n")),
                view.misreads().stream().map(m -> {
                    ExtractedQuestion q = questions.get(m.index());
                    return new PaperQcResponse.Misread(q.getId(), q.getLanguage(), m.current(), m.suggested(),
                            q.getPageNumber(), m.note());
                }).toList(),
                view.lockReason(), view.unlockable(),
                questions.stream().filter(q -> q.getScriptLanguage() != null)
                        .map(q -> new PaperQcResponse.LanguageCheck(q.getId(), q.getQuestionNumber(), q.getPageNumber(),
                                q.getLanguage(), q.getScriptLanguage()))
                        .toList());
    }

    /** Changes a question's number; the question moves to its place in the paper. Returns the paper as it now is. */
    @PutMapping("/{transactionId}/questions/{questionId}/number")
    public PaperQcResponse renumber(@PathVariable String transactionId, @PathVariable UUID questionId,
                                    @RequestBody PaperQcRenumberRequest request, Authentication authentication) {
        qcLockService.requireNotHeldByOther(transactionId, authentication.getName());
        paperQcService.renumber(transactionId, questionId, request.questionNumber(), authentication.getName());
        return get(transactionId);
    }

    /** Saves the typed-in questions, then re-checks the count with the chosen Paper Config. */
    public record DeleteQuestionsRequest(List<UUID> questionIds) {
    }

    /** {@code change}: true sets each question's label to its script's language, false keeps the label. */
    public record LanguageDecisionRequest(List<UUID> questionIds, boolean change) {
    }

    public record UnlockRequest(String reason) {
    }

    public record ChangeSubjectRequest(UUID subjectId) {
    }

    /** Corrects the manuscript's subject; Question QC then waits for "Relevant Questions" to run again. */
    @PutMapping("/{transactionId}/subject")
    public PaperQcResponse changeSubject(@PathVariable String transactionId, @RequestBody ChangeSubjectRequest request,
                                         Authentication authentication) {
        qcLockService.requireNotHeldByOther(transactionId, authentication.getName());
        paperQcService.changeSubject(transactionId, request == null ? null : request.subjectId(), authentication.getName());
        return get(transactionId);
    }

    /** The answer to the language check, for one question or several ("Change all"). Returns the paper as it now is. */
    @PostMapping("/{transactionId}/language-check")
    public PaperQcResponse decideLanguage(@PathVariable String transactionId, @RequestBody LanguageDecisionRequest request,
                                          Authentication authentication) {
        qcLockService.requireNotHeldByOther(transactionId, authentication.getName());
        paperQcService.decideLanguage(transactionId, request.questionIds(), request.change(), authentication.getName());
        return get(transactionId);
    }

    /** Administrator only: reopens Paper QC after Question QC has started — Question QC's reviewed work is discarded. */
    @PostMapping("/{transactionId}/unlock")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public PaperQcResponse unlock(@PathVariable String transactionId, @RequestBody UnlockRequest request,
                                  Authentication authentication) {
        qcLockService.requireNotHeldByOther(transactionId, authentication.getName());
        paperQcService.unlock(transactionId, request == null ? null : request.reason(), authentication.getName());
        return get(transactionId);
    }

    public record EditQuestionRequest(String question, List<String> options) {
    }

    /** Deletes questions completely (e.g. one copy, or both copies of a translated pair), with their error-check results. */
    @PostMapping("/{transactionId}/questions/delete")
    public ResponseEntity<Void> deleteQuestions(@PathVariable String transactionId, @RequestBody DeleteQuestionsRequest request,
                                                Authentication authentication) {
        qcLockService.requireNotHeldByOther(transactionId, authentication.getName());
        paperQcService.delete(transactionId, request == null ? null : request.questionIds(), authentication.getName());
        return ResponseEntity.noContent().build();
    }

    /** Rewrites a question copy's text and options completely. */
    @PutMapping("/{transactionId}/questions/{questionId}")
    public ResponseEntity<Void> editQuestion(@PathVariable String transactionId, @PathVariable UUID questionId,
                                             @RequestBody EditQuestionRequest request, Authentication authentication) {
        qcLockService.requireNotHeldByOther(transactionId, authentication.getName());
        paperQcService.edit(transactionId, questionId, request.question(), request.options(), authentication.getName());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/{transactionId}/questions")
    public PaperQcCountResponse insert(@PathVariable String transactionId, @RequestBody PaperQcInsertRequest request,
                                       Authentication authentication) {
        qcLockService.requireNotHeldByOther(transactionId, authentication.getName());
        if (request.paperConfigId() == null) {
            throw new IllegalArgumentException("Select a Paper Config.");
        }
        List<PaperQcService.Insertion> insertions = request.insertions() == null ? List.of()
                : request.insertions().stream().map(i -> new PaperQcService.Insertion(i.anchorQuestionId(), i.position(),
                        i.copies() == null ? List.of() : i.copies().stream().map(c -> new PaperQcService.NewQuestion(
                                c.questionNumber(), c.language(), c.layout(), c.printColumn(), c.pageNumber(),
                                c.question(), c.options(), c.correctAnswer())).toList())).toList();
        paperQcService.insert(transactionId, insertions, authentication.getName());
        int added = insertions.stream().mapToInt(i -> i.copies().size()).sum();
        PaperQcService.CountCheck check = paperQcService.checkCount(transactionId, request.paperConfigId());
        // Completing the count may complete the manuscript — then it goes to Master Content.
        return toCountResponse(check, added, autoMasterTransferService.transferIfComplete(transactionId, authentication.getName()));
    }

    @GetMapping("/{transactionId}/count-check")
    public PaperQcCountResponse checkCount(@PathVariable String transactionId, @RequestParam UUID paperConfigId) {
        return toCountResponse(paperQcService.checkCount(transactionId, paperConfigId), 0, null);
    }

    private static PaperQcCountResponse toCountResponse(PaperQcService.CountCheck check, int added,
                                                        AutoMasterTransferService.Completion completion) {
        return new PaperQcCountResponse(check.passed(), check.expected(), check.found(), check.problems(), added, completion);
    }

    private static PaperQcResponse.Question toQuestion(ExtractedQuestion q) {
        return new PaperQcResponse.Question(q.getId(), q.getQuestionNumber(), q.getLanguage(), q.getLayout(),
                q.getPrintColumn(), q.getPageNumber(), q.getGroupNumber(), q.getQuestion(), q.getOptions(),
                q.getOptionLabels(), q.getCorrectAnswer(), q.getImagePath() != null);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> handleConflict(IllegalStateException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Void> handleNotFound() {
        return ResponseEntity.notFound().build();
    }
}
