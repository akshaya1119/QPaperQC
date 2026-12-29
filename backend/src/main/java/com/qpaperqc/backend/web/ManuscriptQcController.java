package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.AcceptAllSuggestionsService;
import com.qpaperqc.backend.application.AutoMasterTransferService;
import com.qpaperqc.backend.application.ManuscriptQcService;
import com.qpaperqc.backend.application.PaperQcService;
import com.qpaperqc.backend.application.QcLockService;
import com.qpaperqc.backend.application.QcOrderService;
import com.qpaperqc.backend.application.QuestionQcService;
import com.qpaperqc.backend.application.qc.ManuscriptQcExcelExportService;
import com.qpaperqc.backend.application.qc.ManuscriptQcPdfExportService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcError;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcRun;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcRunRule;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PaperConfigMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.MasterContentBatchRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.PaperConfigMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ProgramMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.SubjectMasterRepository;
import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import com.qpaperqc.backend.web.dto.EditQuestionRequest;
import com.qpaperqc.backend.web.dto.EligibleForReviewResponse;
import com.qpaperqc.backend.web.dto.EligibleManuscriptResponse;
import com.qpaperqc.backend.web.dto.QcErrorResponse;
import com.qpaperqc.backend.web.dto.QcRunProgressResponse;
import com.qpaperqc.backend.web.dto.QcRunRequest;
import com.qpaperqc.backend.web.dto.QcRunResponse;
import com.qpaperqc.backend.web.dto.QcRunRuleResponse;
import com.qpaperqc.backend.web.dto.ReviewErrorRequest;
import com.qpaperqc.backend.web.dto.ReviewErrorResponse;
import com.qpaperqc.backend.web.dto.UpdateErrorRequest;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

/**
 * The Error Processing screen (5th child under "Manuscript" nav) — Administrator + Operator only,
 * same RBAC pattern as Digital Typing. Picks a PROCESSED manuscript, runs selected Error Rule
 * Master rules against it, persists the run (append-only) so results load fast without recomputing.
 */
@RestController
@RequestMapping("/api/v1/tenant/manuscript-qc")
@PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
public class ManuscriptQcController {

    private final ManuscriptQcService manuscriptQcService;
    private final ManuscriptQcExcelExportService excelExportService;
    private final ManuscriptQcPdfExportService pdfExportService;
    private final ManuscriptProcessingTransactionRepository transactionRepository;
    private final ProgramMasterRepository programMasterRepository;
    private final SubjectMasterRepository subjectMasterRepository;
    private final PaperConfigMasterRepository paperConfigMasterRepository;
    private final PaperQcService paperQcService;
    private final QuestionQcService questionQcService;
    private final AcceptAllSuggestionsService acceptAllSuggestionsService;
    private final AutoMasterTransferService autoMasterTransferService;
    private final QcOrderService qcOrderService;
    private final QcLockService qcLockService;
    private final MasterContentBatchRepository masterContentBatchRepository;

    public ManuscriptQcController(ManuscriptQcService manuscriptQcService,
                                   ManuscriptQcExcelExportService excelExportService,
                                   ManuscriptQcPdfExportService pdfExportService,
                                   ManuscriptProcessingTransactionRepository transactionRepository,
                                   ProgramMasterRepository programMasterRepository,
                                   SubjectMasterRepository subjectMasterRepository,
                                   PaperConfigMasterRepository paperConfigMasterRepository,
                                   PaperQcService paperQcService,
                                   QuestionQcService questionQcService,
                                   AcceptAllSuggestionsService acceptAllSuggestionsService,
                                   AutoMasterTransferService autoMasterTransferService,
                                   QcOrderService qcOrderService,
                                   QcLockService qcLockService,
                                   MasterContentBatchRepository masterContentBatchRepository) {
        this.manuscriptQcService = manuscriptQcService;
        this.excelExportService = excelExportService;
        this.pdfExportService = pdfExportService;
        this.transactionRepository = transactionRepository;
        this.programMasterRepository = programMasterRepository;
        this.subjectMasterRepository = subjectMasterRepository;
        this.paperConfigMasterRepository = paperConfigMasterRepository;
        this.paperQcService = paperQcService;
        this.questionQcService = questionQcService;
        this.acceptAllSuggestionsService = acceptAllSuggestionsService;
        this.autoMasterTransferService = autoMasterTransferService;
        this.qcOrderService = qcOrderService;
        this.qcLockService = qcLockService;
        this.masterContentBatchRepository = masterContentBatchRepository;
    }

    /** Error QC screen's manuscript picker — Program/Subject/Code/Manuscript Name, only manuscripts
     * that actually have a QC run already. */
    /** One row's live status on Manuscript QC: who has it open, and when its QC was completed. */
    public record LiveStatusResponse(String transactionId, String qcOpenBy, String qcOpenScreen,
                                     java.time.Instant qcOpenSince, java.time.OffsetDateTime qcDoneAt) {
    }

    /** What Manuscript QC refreshes every 30 seconds for the rows on screen — cheap (one query plus
     * the in-memory QC holds), unlike the full search, which also counts each paper's questions. */
    @GetMapping("/live-status")
    public List<LiveStatusResponse> liveStatus(@RequestParam List<String> ids) {
        if (ids.size() > 500) {
            throw new IllegalArgumentException("Too many manuscripts at once.");
        }
        Map<String, java.time.OffsetDateTime> doneAt = new java.util.HashMap<>();
        for (MasterContentBatchRepository.LastTransfer t : masterContentBatchRepository.findLastTransfers(ids)) {
            doneAt.put(t.getTransactionId(), t.getTransferredAt());
        }
        return ids.stream().map(id -> {
            QcLockService.Holder holder = qcLockService.holder(id).orElse(null);
            return new LiveStatusResponse(id, holder == null ? null : holder.username(),
                    holder == null ? null : holder.screen(), holder == null ? null : holder.since(), doneAt.get(id));
        }).toList();
    }

    @GetMapping("/eligible-for-review")
    public List<EligibleForReviewResponse> eligibleForReview(
            @RequestParam(required = false) UUID programId,
            @RequestParam(required = false) UUID subjectId,
            @RequestParam(required = false) String code,
            @RequestParam(required = false) String fileName) {
        return manuscriptQcService.findEligibleForReview(programId, subjectId, code, fileName).stream()
                .map(this::toEligibleForReviewResponse)
                .toList();
    }

    /** Error QC screen's correction action. */
    @PutMapping("/errors/{errorId}")
    public ResponseEntity<QcErrorResponse> updateError(@PathVariable UUID errorId,
                                                        @RequestBody UpdateErrorRequest request,
                                                        Authentication authentication) {
        qcOrderService.requireQuestionQcForError(errorId);
        var updated = manuscriptQcService.updateError(
                errorId, request.status(), request.suggestedCorrection(), authentication.getName());
        qcOrderService.markQuestionQcStartedForError(errorId);
        return ResponseEntity.ok(toErrorResponse(updated));
    }

    /** Question QC's "Edit question" — rewrites one copy's text and options; returns them as saved. */
    @PutMapping("/questions/{questionId}")
    public Map<String, Object> editQuestion(@PathVariable UUID questionId, @RequestBody EditQuestionRequest request,
                                            Authentication authentication) {
        qcOrderService.requireQuestionQcForQuestion(questionId);
        com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion saved =
                questionQcService.editQuestion(questionId, request.question(), request.options(), authentication.getName());
        qcOrderService.markQuestionQcStartedForQuestion(questionId);
        Map<String, Object> response = new java.util.LinkedHashMap<>();
        response.put("id", saved.getId());
        response.put("question", saved.getQuestion());
        response.put("options", List.copyOf(saved.getOptions()));
        return response;
    }

    /** Question QC's review action — status / correction, optionally writing the correction into
     * the question when it is marked FIXED. */
    @PutMapping("/errors/{errorId}/review")
    public ReviewErrorResponse reviewError(@PathVariable UUID errorId, @RequestBody ReviewErrorRequest request,
                                           Authentication authentication) {
        qcOrderService.requireQuestionQcForError(errorId);
        QuestionQcService.ReviewResult result = questionQcService.review(errorId, request.status(),
                request.suggestedCorrection(), request.applyToQuestion(), authentication.getName());
        qcOrderService.markQuestionQcStarted(result.error().getTransactionId());
        // The last error marked Fixed may complete the manuscript — then it goes to Master Content.
        AutoMasterTransferService.Completion completion = request.status() != null
                ? autoMasterTransferService.transferIfComplete(result.error().getTransactionId(), authentication.getName())
                : autoMasterTransferService.status(result.error().getTransactionId());
        return new ReviewErrorResponse(toErrorResponse(result.error()), result.appliedTo(), result.applyNote(), completion,
                result.question());
    }

    public record AcceptSelectedRequest(List<UUID> errorIds) {
    }

    /** Question QC done, with questions edited in it: re-check just those (any new errors join Question
     * QC; the reviewed ones keep their decisions). Poll {@code /runs/{progressId}/progress}. */
    @PostMapping("/{transactionId}/recheck-edited")
    public ManuscriptQcService.Recheck recheckEdited(@PathVariable String transactionId, Authentication authentication) {
        qcOrderService.requireQuestionQc(transactionId);
        ManuscriptQcService.Recheck recheck = manuscriptQcService.startRecheck(transactionId);
        manuscriptQcService.recheckEditedInBackground(transactionId, TenantContext.get(), recheck.progressId(),
                authentication.getName());
        return recheck;
    }

    /** Question QC done, with questions edited in it: "I am confident — finish" — no re-check; recorded,
     * then the manuscript goes to Master Content if everything else is complete. */
    @PostMapping("/{transactionId}/finish-confident")
    public AutoMasterTransferService.Completion finishConfident(@PathVariable String transactionId,
                                                                Authentication authentication) {
        qcOrderService.requireQuestionQc(transactionId);
        manuscriptQcService.finishWithoutRecheck(transactionId, authentication.getName());
        return autoMasterTransferService.transferIfComplete(transactionId, authentication.getName());
    }

    /** Question QC's "Accept suggestions for N selected" — Administrators and Operators (class level). */
    @PostMapping("/{transactionId}/accept-selected")
    public Map<String, Object> acceptSelected(@PathVariable String transactionId, @RequestBody AcceptSelectedRequest request,
                                              Authentication authentication) {
        qcOrderService.requireQuestionQc(transactionId);
        AcceptAllSuggestionsService.SelectedResult result = acceptAllSuggestionsService.acceptSelected(
                transactionId, request == null ? null : request.errorIds(), authentication.getName());
        qcOrderService.markQuestionQcStarted(transactionId);
        AutoMasterTransferService.Completion completion =
                autoMasterTransferService.transferIfComplete(transactionId, authentication.getName());
        Map<String, Object> response = new java.util.LinkedHashMap<>();
        response.put("result", result);
        response.put("completion", completion);
        return response;
    }

    /** TEMPORARY (testing aid, Administrator only): Question QC's "Accept all suggestions" — closes
     * every open error, writing suggested corrections into the questions, then sends the manuscript
     * to Master Content if that completes its review. */
    @PostMapping("/{transactionId}/accept-all-suggestions")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public Map<String, Object> acceptAllSuggestions(@PathVariable String transactionId, Authentication authentication) {
        qcOrderService.requireQuestionQc(transactionId);
        AcceptAllSuggestionsService.Result result = acceptAllSuggestionsService.acceptAll(transactionId, authentication.getName());
        qcOrderService.markQuestionQcStarted(transactionId);
        AutoMasterTransferService.Completion completion =
                autoMasterTransferService.transferIfComplete(transactionId, authentication.getName());
        Map<String, Object> response = new java.util.LinkedHashMap<>();
        response.put("result", result);
        response.put("completion", completion);
        return response;
    }

    /** Whether Question QC may be done yet — Paper QC complete and an error check run after its last change. */
    @GetMapping("/{transactionId}/question-qc-gate")
    public QcOrderService.Gate questionQcGate(@PathVariable String transactionId) {
        return qcOrderService.questionQc(transactionId);
    }

    /** Whether the manuscript has gone to Master Content — or what is left before it goes automatically. */
    @GetMapping("/{transactionId}/completion")
    public AutoMasterTransferService.Completion completion(@PathVariable String transactionId) {
        return autoMasterTransferService.status(transactionId);
    }

    /** Sends a finished manuscript to Master Content now — for one finished before automatic
     * transfer existed. Does nothing unless the review is complete. */
    @PostMapping("/{transactionId}/completion/transfer")
    public AutoMasterTransferService.Completion transferIfComplete(@PathVariable String transactionId,
                                                                    Authentication authentication) {
        return autoMasterTransferService.transferIfComplete(transactionId, authentication.getName());
    }

    /** Question QC's History: every logged change to each of the run's errors, newest first. */
    @GetMapping("/runs/{runId}/history")
    public Map<UUID, List<QuestionQcService.HistoryEntry>> history(@PathVariable UUID runId) {
        return questionQcService.history(runId);
    }

    /** One error's History — what Question QC refreshes after a review or edit. */
    @GetMapping("/errors/{errorId}/history")
    public List<QuestionQcService.HistoryEntry> errorHistory(@PathVariable UUID errorId) {
        return questionQcService.historyFor(errorId);
    }

    public record QcLockRequest(String screen, boolean takeOver) {
    }

    /** {@code held}: this screen may work on the manuscript; otherwise who has it open. */
    public record QcLockResponse(boolean held, String lockedBy, String screen, java.time.Instant since,
                                 boolean canTakeOver) {
    }

    private static final java.util.Set<String> QC_SCREENS = java.util.Set.of("Paper QC", "Question QC");

    /** Opening (and every half minute while open) Paper QC or Question QC: only one person at a
     * time works on a manuscript's QC. An Administrator may take over a manuscript someone left open. */
    @PostMapping("/{transactionId}/lock")
    public QcLockResponse lock(@PathVariable String transactionId, @RequestBody QcLockRequest request,
                               Authentication authentication) {
        if (request == null || !QC_SCREENS.contains(request.screen())) {
            throw new IllegalArgumentException("Unknown screen.");
        }
        boolean admin = authentication.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMINISTRATOR"));
        QcLockService.Result result = qcLockService.acquire(transactionId, authentication.getName(), request.screen(),
                request.takeOver() && admin);
        QcLockService.Holder h = result.holder();
        return new QcLockResponse(result.held(), h.username(), h.screen(), h.since(), admin && !result.held());
    }

    /** Leaving Paper QC or Question QC. */
    @DeleteMapping("/{transactionId}/lock")
    public ResponseEntity<Void> unlock(@PathVariable String transactionId, Authentication authentication) {
        qcLockService.release(transactionId, authentication.getName());
        return ResponseEntity.noContent().build();
    }

    private EligibleForReviewResponse toEligibleForReviewResponse(ManuscriptProcessingTransaction t) {
        String programName = programMasterRepository.findById(t.getProgramId())
                .map(p -> p.getProgramName())
                .orElse(null);
        String subjectName = subjectMasterRepository.findById(t.getSubjectId())
                .map(s -> s.getSubjectName())
                .orElse(null);
        QcOrderService.Gate gate = qcOrderService.questionQc(t.getTransactionId());
        QcLockService.Holder holder = qcLockService.holder(t.getTransactionId()).orElse(null);
        // QC is done once the review is complete — that is exactly when it goes to Master Content.
        java.time.OffsetDateTime qcDoneAt = masterContentBatchRepository
                .findTopByTransactionIdOrderByTransferredAtDesc(t.getTransactionId())
                .map(b -> b.getTransferredAt())
                .orElse(null);
        return new EligibleForReviewResponse(t.getTransactionId(), programName, subjectName, t.getCode(), t.getOriginalFileName(),
                gate.toFix(), gate.reason(),
                holder == null ? null : holder.username(), holder == null ? null : holder.screen(),
                holder == null ? null : holder.since(), qcDoneAt);
    }

    @GetMapping("/eligible")
    public List<EligibleManuscriptResponse> eligible() {
        int totalRules = manuscriptQcService.countTotalErrorRules();
        Map<String, Integer> checkedByTx = manuscriptQcService.getRulesCheckedCountsByTransaction();
        return manuscriptQcService.findEligible().stream()
                .map(t -> {
                    int checked = checkedByTx.getOrDefault(t.getTransactionId(), 0);
                    String status = checked <= 0
                            ? "PENDING"
                            : (totalRules > 0 && checked >= totalRules ? "DONE" : "PARTIAL");
                    return new EligibleManuscriptResponse(
                            t.getTransactionId(),
                            manuscriptQcService.resolveGroupName(t),
                            t.getCode(),
                            t.getOriginalFileName(),
                            subjectMasterRepository.findById(t.getSubjectId()).map(s -> s.getSubjectName()).orElse(null),
                            status,
                            checked,
                            totalRules);
                })
                .toList();
    }

    /**
     * Kicks off a run and returns immediately (202) rather than blocking until every rule has been
     * checked — the LLM-based rules alone can take well past a minute. The Error Processing screen
     * polls {@link #progress} to show live progress, then re-fetches the finished result once done.
     */
    @PostMapping("/{transactionId}/runs")
    public ResponseEntity<QcRunResponse> run(@PathVariable String transactionId,
                                              @Valid @RequestBody QcRunRequest request,
                                              Authentication authentication) {
        qcOrderService.requireLanguageCheckAnswered(transactionId);
        ManuscriptQcRun run = manuscriptQcService.startRun(
                transactionId, request.paperConfigId(), request.rules(), authentication.getName());
        manuscriptQcService.runInBackground(
                transactionId, TenantContext.get(), run.getRunId(), request.rules(), authentication.getName());
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(toResponse(run));
    }

    @GetMapping("/runs/{runId}/progress")
    public ResponseEntity<QcRunProgressResponse> progress(@PathVariable UUID runId) {
        return manuscriptQcService.getProgress(runId)
                .map(p -> ResponseEntity.ok(new QcRunProgressResponse(p.runId(), p.status(), p.startedAt(),
                        p.completedRules().stream()
                                .map(r -> new QcRunProgressResponse.CompletedRuleResponse(r.ruleName(), r.durationMs(), r.errorCount()))
                                .toList(),
                        p.allRuleNames(), p.currentRuleName(), p.currentPhase(), p.totalDurationMs(), p.errorMessage())))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/{transactionId}/runs/latest")
    public ResponseEntity<QcRunResponse> latest(@PathVariable String transactionId) {
        Optional<ManuscriptQcRun> run = manuscriptQcService.findLatestRun(transactionId);
        return run.map(r -> ResponseEntity.ok(toResponse(r))).orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/runs/{runId}/excel")
    public ResponseEntity<byte[]> downloadExcel(@PathVariable UUID runId) {
        ManuscriptQcRun run = manuscriptQcService.getRun(runId);
        List<ManuscriptQcError> errors = manuscriptQcService.findRunErrors(runId);
        byte[] excelBytes = excelExportService.export(errors);

        String filename = run.getTransactionId() + "-qc-errors.xlsx";
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .body(excelBytes);
    }

    /** Same run results as the Excel download, as a gridded landscape PDF headed by the rules
     * processed and the run's processing time — see ManuscriptQcPdfExportService. */
    @GetMapping("/runs/{runId}/pdf")
    public ResponseEntity<byte[]> downloadPdf(@PathVariable UUID runId) {
        ManuscriptQcRun run = manuscriptQcService.getRun(runId);
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(run.getTransactionId())
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + run.getTransactionId()));
        String programName = programMasterRepository.findById(transaction.getProgramId())
                .map(p -> p.getProgramName())
                .orElse(null);
        String subjectName = subjectMasterRepository.findById(transaction.getSubjectId())
                .map(s -> s.getSubjectName())
                .orElse(null);
        ManuscriptQcPdfExportService.ReportHeader header = new ManuscriptQcPdfExportService.ReportHeader(
                transaction.getOriginalFileName(), transaction.getTransactionId(), transaction.getCode(),
                programName, subjectName);

        byte[] pdfBytes = pdfExportService.export(header, run, manuscriptQcService.findRunRules(runId),
                manuscriptQcService.findRunErrors(runId));

        String filename = run.getTransactionId() + "-qc-errors.pdf";
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .body(pdfBytes);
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

    private QcRunResponse toResponse(ManuscriptQcRun run) {
        List<QcRunRuleResponse> rules = manuscriptQcService.findRunRules(run.getRunId()).stream()
                .map(this::toRuleResponse)
                .toList();
        List<QcErrorResponse> errors = manuscriptQcService.findRunErrors(run.getRunId()).stream()
                .map(this::toErrorResponse)
                .toList();

        PaperConfigMaster paperConfig = run.getPaperConfigId() != null
                ? paperConfigMasterRepository.findById(run.getPaperConfigId()).orElse(null)
                : null;

        return new QcRunResponse(run.getRunId(), run.getTransactionId(), run.getExecutedBy(), run.getExecutedAt(),
                run.getPaperConfigId(), paperConfig != null ? paperConfig.getCode() : null,
                paperConfig != null ? paperConfig.getConfigName() : null, rules, errors);
    }

    private QcRunRuleResponse toRuleResponse(ManuscriptQcRunRule runRule) {
        return new QcRunRuleResponse(
                runRule.getRuleId(), runRule.getRuleName(), runRule.getParameter(), runRule.isVisual(), runRule.getVerdict(),
                runRule.getLanguagesChecked() == null ? null : List.of(runRule.getLanguagesChecked().split(",")));
    }

    private QcErrorResponse toErrorResponse(ManuscriptQcError error) {
        return new QcErrorResponse(
                error.getErrorId(), error.getRuleId(), error.getRuleName(), error.getQuestionNumber(),
                error.getQuestionId(), error.getRelatedQuestionId(), error.getLanguage(), error.getCategory(),
                error.getSeverity(), error.getDetectedText(), error.getSuggestedCorrection(), error.getDescription(),
                error.getExpectedValue(), error.getActualValue(), error.getStatus());
    }
}
