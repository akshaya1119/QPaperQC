package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.ManuscriptProcessingService;
import com.qpaperqc.backend.application.preview.ManuscriptPreviewService;
import com.qpaperqc.backend.application.extraction.QuestionExcelExportService;
import com.qpaperqc.backend.application.extraction.QuestionPdfExportService;
import com.qpaperqc.backend.application.extraction.QuestionExtractionService;
import com.qpaperqc.backend.application.extraction.QuestionGroupRow;
import com.qpaperqc.backend.application.extraction.QuestionGroupService;
import com.qpaperqc.backend.application.extraction.QuestionRow;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestionGroup;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractionRecord;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ProgramMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.SubjectMasterRepository;
import com.qpaperqc.backend.infrastructure.storage.FileStorageService;
import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import com.qpaperqc.backend.web.dto.ExtractedQuestionResponse;
import com.qpaperqc.backend.web.dto.ExtractionResultResponse;
import com.qpaperqc.backend.web.dto.ManuscriptProcessingResponse;
import com.qpaperqc.backend.web.dto.QuestionGroupResponse;
import com.qpaperqc.backend.web.dto.QuestionGroupsUpdateRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.util.DigestUtils;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenant/manuscript-transactions")
public class ManuscriptProcessingController {

    private final ManuscriptProcessingService manuscriptProcessingService;
    private final QuestionExtractionService questionExtractionService;
    private final QuestionExcelExportService questionExcelExportService;
    private final QuestionPdfExportService questionPdfExportService;
    private final QuestionGroupService questionGroupService;
    private final ProgramMasterRepository programMasterRepository;
    private final SubjectMasterRepository subjectMasterRepository;
    private final ManuscriptProcessingTransactionRepository transactionRepository;
    private final FileStorageService fileStorageService;
    private final ManuscriptPreviewService previewService;

    public ManuscriptProcessingController(ManuscriptProcessingService manuscriptProcessingService,
                                           QuestionExtractionService questionExtractionService,
                                           QuestionGroupService questionGroupService,
                                           QuestionExcelExportService questionExcelExportService,
                                           ProgramMasterRepository programMasterRepository,
                                           SubjectMasterRepository subjectMasterRepository,
                                           ManuscriptProcessingTransactionRepository transactionRepository,
                                           FileStorageService fileStorageService,
                                           QuestionPdfExportService questionPdfExportService,
                                           ManuscriptPreviewService previewService) {
        this.previewService = previewService;
        this.manuscriptProcessingService = manuscriptProcessingService;
        this.questionExtractionService = questionExtractionService;
        this.questionGroupService = questionGroupService;
        this.questionExcelExportService = questionExcelExportService;
        this.questionPdfExportService = questionPdfExportService;
        this.programMasterRepository = programMasterRepository;
        this.fileStorageService = fileStorageService;
        this.subjectMasterRepository = subjectMasterRepository;
        this.transactionRepository = transactionRepository;
    }

    // Step 1 (Receiving Manuscript) — narrowed to Administrator/Operator per the confirmed
    // three-step RBAC (Reviewer no longer has a role in this specific action, unlike the old
    // single-step flow's broader access — Reviewer still retains full visibility via search()/get()).
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
    public ResponseEntity<ManuscriptProcessingResponse> create(
            @RequestParam UUID programId,
            @RequestParam UUID subjectId,
            @RequestParam String code,
            @RequestParam LocalDate processingDate,
            @RequestParam(required = false) String language,
            @RequestParam(required = false) String field1,
            @RequestParam(required = false) String field2,
            @RequestParam(required = false) String field3,
            @RequestParam(required = false) String field4,
            @RequestParam(required = false) String field5,
            @RequestParam(required = false, defaultValue = "false") boolean imageCaptureEnabled,
            @RequestParam(required = false, defaultValue = "false") boolean sectionedPaper,
            @RequestParam("file") MultipartFile file,
            Authentication authentication) {
        // Step 1 (Receiving Manuscript) only persists — extraction is no longer auto-triggered
        // here. It now starts explicitly in step 3 (Digital Typing), via startProcessing() below.
        ManuscriptProcessingTransaction created = manuscriptProcessingService.create(
                programId, subjectId, code, processingDate, language, field1, field2, field3, field4, field5,
                imageCaptureEnabled, sectionedPaper, file, authentication.getName());

        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(created));
    }

    /** Step 2 (Defining Priority) — Administrator only, per the confirmed RBAC decision (no separate Supervisor role). */
    @PutMapping("/{transactionId}/priority")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<ManuscriptProcessingResponse> updatePriority(
            @PathVariable String transactionId,
            @RequestBody PriorityUpdateRequest request,
            Authentication authentication) {
        ManuscriptProcessingTransaction updated =
                manuscriptProcessingService.updatePriority(transactionId, request.priority(), authentication.getName());
        return ResponseEntity.ok(toResponse(updated));
    }

    /** Step 3 (Digital Typing) queue — always the priority-ordered pending list, no filters. */
    @GetMapping("/pending-queue")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
    public List<ManuscriptProcessingResponse> pendingQueue() {
        return manuscriptProcessingService.findPendingQueue().stream().map(this::toResponse).toList();
    }

    /** Preview Manuscript list — every manuscript still waiting for Digital Typing, with whether it has been previewed. */
    @GetMapping("/preview-queue")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
    public List<ManuscriptProcessingResponse> previewQueue() {
        return previewService.queue().stream().map(this::toResponse).toList();
    }

    /** Preview Manuscript — the AI's suggested clockwise turn per page, if the check has run on the current file. */
    @GetMapping("/{transactionId}/preview")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
    public PreviewResponse preview(@PathVariable String transactionId) {
        ManuscriptProcessingTransaction transaction = previewService.get(transactionId);
        return new PreviewResponse(toResponse(transaction), previewService.suggestions(transaction),
                transaction.getOriginalFilePath() != null);
    }

    /** Preview Manuscript — runs the AI orientation check (a few seconds; reuses an earlier result for the same file). */
    @PostMapping("/{transactionId}/preview/detect-orientation")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
    public Map<String, List<Integer>> detectOrientation(@PathVariable String transactionId) {
        return Map.of("suggestions", previewService.detectOrientation(transactionId));
    }

    /** Preview Manuscript save — turns the listed pages and releases the manuscript to Digital Typing. */
    @PostMapping("/{transactionId}/preview")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
    public PreviewResponse savePreview(@PathVariable String transactionId, @RequestBody PreviewSaveRequest request,
                                       Authentication authentication) {
        Map<Integer, Integer> turns = new java.util.HashMap<>();
        if (request.turns() != null) {
            request.turns().forEach(t -> turns.merge(t.page(), t.degrees() == null ? 0 : t.degrees(), Integer::sum));
        }
        ManuscriptProcessingTransaction saved = previewService.save(transactionId, turns, authentication.getName());
        return new PreviewResponse(toResponse(saved), previewService.suggestions(saved), saved.getOriginalFilePath() != null);
    }

    /** Digital Typing — manuscripts whose extraction failed, newest first, with their reasons. */
    @GetMapping("/failed")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
    public List<ManuscriptProcessingResponse> failed() {
        return manuscriptProcessingService.findFailed().stream().map(this::toResponse).toList();
    }

    /** Digital Typing — "Retry extraction" on a failed manuscript: runs the whole extraction again. */
    @PostMapping("/{transactionId}/retry-extraction")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
    public ResponseEntity<ManuscriptProcessingResponse> retryExtraction(@PathVariable String transactionId,
                                                                        Authentication authentication) {
        ManuscriptProcessingTransaction updated =
                manuscriptProcessingService.retryExtraction(transactionId, authentication.getName());
        // Started only after retryExtraction()'s transaction has committed, as for Start Processing.
        questionExtractionService.extractAsync(updated.getTransactionId(), TenantContext.get());
        return ResponseEntity.ok(toResponse(updated));
    }

    /** Step 3 (Digital Typing) claim — flips to UNDER_PROCESSING, then kicks off the same extraction pipeline. */
    @PostMapping("/{transactionId}/start-processing")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
    public ResponseEntity<ManuscriptProcessingResponse> startProcessing(
            @PathVariable String transactionId, Authentication authentication) {
        ManuscriptProcessingTransaction updated =
                manuscriptProcessingService.startProcessing(transactionId, authentication.getName());

        // Triggered only after startProcessing()'s own @Transactional method has returned (and
        // therefore committed) — same reasoning as the old create()-time trigger this replaces.
        questionExtractionService.extractAsync(updated.getTransactionId(), TenantContext.get());

        return ResponseEntity.ok(toResponse(updated));
    }

    /**
     * Powers the Manuscript Processing Log screen (design spec §3's "Search Audit &amp; Activity
     * Logs" row: Administrator gets full access to every filter; Operator is restricted to their
     * own uploads regardless of what {@code uploadedBy} they pass — Reviewer has no narrower
     * "batch" concept in this schema to restrict by, so is treated the same as Administrator).
     */
    @GetMapping
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR', 'REVIEWER')")
    public List<ManuscriptProcessingResponse> search(
            @RequestParam(required = false) String uploadedBy,
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate,
            @RequestParam(required = false) String fileName,
            @RequestParam(required = false) String code,
            Authentication authentication) {

        String effectiveUploadedBy = isOperator(authentication) ? authentication.getName() : uploadedBy;

        OffsetDateTime from = fromDate != null ? fromDate.atStartOfDay(ZoneOffset.UTC).toOffsetDateTime() : null;
        // Exclusive upper bound at the start of the day AFTER toDate, so the whole toDate day is included.
        OffsetDateTime to = toDate != null ? toDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toOffsetDateTime() : null;

        return manuscriptProcessingService.search(effectiveUploadedBy, from, to, fileName, code)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    /** The Log screen's search, one page at a time (newest first, as {@link #search} returns it). */
    @GetMapping("/page")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR', 'REVIEWER')")
    public ManuscriptLogPageResponse searchPage(
            @RequestParam(required = false) String uploadedBy,
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate,
            @RequestParam(required = false) String fileName,
            @RequestParam(required = false) String code,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size,
            Authentication authentication) {

        String effectiveUploadedBy = isOperator(authentication) ? authentication.getName() : uploadedBy;
        OffsetDateTime from = fromDate != null ? fromDate.atStartOfDay(ZoneOffset.UTC).toOffsetDateTime() : null;
        OffsetDateTime to = toDate != null ? toDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toOffsetDateTime() : null;

        var all = manuscriptProcessingService.search(effectiveUploadedBy, from, to, fileName, code);
        int pageSize = Math.min(Math.max(1, size), 200);
        int totalPages = (int) Math.ceil(all.size() / (double) pageSize);
        int pageIndex = Math.min(Math.max(0, page), Math.max(0, totalPages - 1));
        int fromIndex = Math.min(all.size(), pageIndex * pageSize);
        int toIndex = Math.min(all.size(), fromIndex + pageSize);
        return new ManuscriptLogPageResponse(
                all.subList(fromIndex, toIndex).stream().map(this::toResponse).toList(),
                pageIndex, pageSize, all.size(), totalPages);
    }

    public record ManuscriptLogPageResponse(List<ManuscriptProcessingResponse> items, int page, int size,
                                            long totalElements, int totalPages) {}

    /**
     * Reports → "Manuscript Status" screen. Deliberately a separate endpoint from {@link #search}
     * rather than widening that one's RBAC: {@code search()} backs the Log screen, scoped to
     * design spec §3's stricter "Search Audit &amp; Activity Logs" row (Management excluded).
     * This one backs a Reports screen, scoped to the broader "View System Dashboards &amp;
     * Analytics" row (Management gets Full Access; Operator still self-scoped, matching
     * "Limited"). Same underlying query, with the added processed-by/processed-date-range filters.
     */
    @GetMapping("/status-report")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR', 'REVIEWER', 'MANAGEMENT')")
    public List<ManuscriptProcessingResponse> statusReport(
            @RequestParam(required = false) String fileName,
            @RequestParam(required = false) LocalDate receivedFromDate,
            @RequestParam(required = false) LocalDate receivedToDate,
            @RequestParam(required = false) String processedBy,
            @RequestParam(required = false) LocalDate processedFromDate,
            @RequestParam(required = false) LocalDate processedToDate,
            Authentication authentication) {

        String effectiveProcessedBy = isOperator(authentication) ? authentication.getName() : processedBy;

        OffsetDateTime receivedFrom = toStartOfDayUtc(receivedFromDate);
        OffsetDateTime receivedTo = toExclusiveEndOfDayUtc(receivedToDate);
        OffsetDateTime processedFrom = toStartOfDayUtc(processedFromDate);
        OffsetDateTime processedTo = toExclusiveEndOfDayUtc(processedToDate);

        return manuscriptProcessingService.search(
                        null, receivedFrom, receivedTo, fileName, null, effectiveProcessedBy, processedFrom, processedTo)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    private OffsetDateTime toStartOfDayUtc(LocalDate date) {
        return date != null ? date.atStartOfDay(ZoneOffset.UTC).toOffsetDateTime() : null;
    }

    // Exclusive upper bound at the start of the day AFTER the given date, so the whole day is included.
    private OffsetDateTime toExclusiveEndOfDayUtc(LocalDate date) {
        return date != null ? date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toOffsetDateTime() : null;
    }

    private boolean isOperator(Authentication authentication) {
        return authentication.getAuthorities().stream()
                .anyMatch(authority -> authority.getAuthority().equals("ROLE_OPERATOR"));
    }

    @GetMapping("/{transactionId}")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR', 'REVIEWER')")
    public ResponseEntity<ManuscriptProcessingResponse> get(@PathVariable String transactionId) {
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));
        return ResponseEntity.ok(toResponse(transaction));
    }

    /** Streams the manuscript's original uploaded file (PDF or, if that's what was uploaded, an
     * image) — backs the Error Report's "View Original Document" split-screen viewer.
     * A stored file never changes (a turned copy gets a new path), so the path's hash is the ETag:
     * the browser keeps the file and re-opening it costs a 304 instead of the whole PDF. */
    @GetMapping("/{transactionId}/file")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR', 'REVIEWER')")
    public ResponseEntity<byte[]> file(@PathVariable String transactionId,
                                       @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) {
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));
        String etag = "\"" + DigestUtils.md5DigestAsHex(transaction.getFilePath().getBytes(java.nio.charset.StandardCharsets.UTF_8)) + "\"";
        CacheControl cache = CacheControl.noCache().cachePrivate();
        if (etag.equals(ifNoneMatch)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(etag).cacheControl(cache).build();
        }
        byte[] bytes = fileStorageService.read(transaction.getFilePath());
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(transaction.getFileContentType()))
                .eTag(etag)
                .cacheControl(cache)
                .body(bytes);
    }

    /** Streams a single question's cropped diagram/image, if one was captured — see
     * {@code ExtractedQuestion.imagePath} and the design spec's image-capture discussion. */
    @GetMapping("/{transactionId}/questions/{questionId}/image")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR', 'REVIEWER')")
    public ResponseEntity<byte[]> questionImage(@PathVariable String transactionId, @PathVariable UUID questionId) {
        ExtractionRecord record = questionExtractionService.getLatestExtractionRecord(transactionId);
        if (record == null) {
            return ResponseEntity.notFound().build();
        }
        String imagePath = record.getQuestions().stream()
                .filter(q -> q.getId().equals(questionId))
                .map(ExtractedQuestion::getImagePath)
                .findFirst()
                .orElse(null);
        if (imagePath == null) {
            return ResponseEntity.notFound().build();
        }
        byte[] bytes = fileStorageService.read(imagePath);
        return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).body(bytes);
    }

    @GetMapping("/{transactionId}/questions")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR', 'REVIEWER')")
    public ResponseEntity<ExtractionResultResponse> questions(@PathVariable String transactionId) {
        ExtractionRecord record = questionExtractionService.getLatestExtractionRecord(transactionId);
        if (record == null) {
            return ResponseEntity.notFound().build();
        }

        return ResponseEntity.ok(toExtractionResponse(record));
    }

    /** Review editor for question groups — replaces the whole set of passage / shared-figure groups. */
    @PutMapping("/{transactionId}/question-groups")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
    public ResponseEntity<ExtractionResultResponse> updateQuestionGroups(@PathVariable String transactionId,
                                                                        @RequestBody QuestionGroupsUpdateRequest request,
                                                                        Authentication authentication) {
        ExtractionRecord record = questionGroupService.replaceGroups(transactionId,
                request.groups() == null ? List.of() : request.groups(), authentication.getName());
        return ResponseEntity.ok(toExtractionResponse(record));
    }

    private ExtractionResultResponse toExtractionResponse(ExtractionRecord record) {
        List<ExtractedQuestionResponse> questions = record.getQuestions().stream()
                .map(this::toQuestionResponse)
                .toList();
        List<QuestionGroupResponse> groups = record.getGroups().stream()
                .map(g -> new QuestionGroupResponse(g.getGroupNumber(), g.getLanguage(), g.getKind(), g.getHeading(),
                        g.getPassageText(), g.getPageNumber(), g.getImagePath() != null))
                .toList();
        return new ExtractionResultResponse(
                record.getFileName(), record.getLanguage(), record.getQuestionCount(), record.getCreatedAt(), questions, groups,
                record.getReviewNotes() == null ? List.of() : List.of(record.getReviewNotes().split("\n")));
    }

    @GetMapping("/{transactionId}/questions/excel")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR', 'REVIEWER')")
    public ResponseEntity<byte[]> downloadExcel(@PathVariable String transactionId) {
        ExtractionRecord record = questionExtractionService.getLatestExtractionRecord(transactionId);
        if (record == null) {
            return ResponseEntity.notFound().build();
        }

        List<QuestionRow> rows = record.getQuestions().stream().map(this::toQuestionRow).toList();
        List<QuestionGroupRow> groups = record.getGroups().stream().map(this::toGroupRow).toList();
        byte[] excelBytes = questionExcelExportService.export(rows, groups, transactionId);

        String filename = transactionId + "-questions.xlsx";
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .body(excelBytes);
    }

    /** The manuscript's questions as a PDF — the same rows as the Excel, as they are saved now
     * (so including Paper QC additions and Question QC corrections). */
    @GetMapping("/{transactionId}/questions/pdf")
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR', 'REVIEWER')")
    public ResponseEntity<byte[]> downloadPdf(@PathVariable String transactionId) {
        ExtractionRecord record = questionExtractionService.getLatestExtractionRecord(transactionId);
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId).orElse(null);
        if (record == null || transaction == null) {
            return ResponseEntity.notFound().build();
        }
        String programName = programMasterRepository.findById(transaction.getProgramId()).map(p -> p.getProgramName()).orElse(null);
        String subjectName = subjectMasterRepository.findById(transaction.getSubjectId()).map(s -> s.getSubjectName()).orElse(null);
        String details = java.util.stream.Stream.of(programName, subjectName, transaction.getCode(), record.getQuestionCount() + " questions")
                .filter(v -> v != null && !v.isBlank())
                .collect(java.util.stream.Collectors.joining(" · "));

        List<QuestionRow> rows = record.getQuestions().stream().map(this::toQuestionRow).toList();
        List<QuestionGroupRow> groups = record.getGroups().stream().map(this::toGroupRow).toList();
        byte[] pdf = questionPdfExportService.export(rows, groups,
                new QuestionPdfExportService.Header(transaction.getOriginalFileName(), details));

        String filename = transactionId + "-questions.pdf";
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .body(pdf);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Void> handleNotFound() {
        return ResponseEntity.notFound().build();
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> handleConflict(IllegalStateException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, String>> handleTooLarge() {
        return ResponseEntity.badRequest().body(Map.of("error", "File is too large (max 40MB)"));
    }

    private QuestionRow toQuestionRow(ExtractedQuestion question) {
        return new QuestionRow(
                question.getQuestionNumber(), question.getLanguage(), question.getQuestion(),
                question.getOptions(), question.getOptionLabels(), question.getCorrectAnswer(),
                question.getPageNumber(), null, null,
                question.getGroupNumber() == null ? null : "G" + question.getGroupNumber(), question.getLayout(),
                question.getPrintColumn());
    }

    private QuestionGroupRow toGroupRow(ExtractedQuestionGroup group) {
        return new QuestionGroupRow("G" + group.getGroupNumber(), group.getKind(), group.getLanguage(),
                group.getHeading(), group.getPassageText(), group.getPageNumber(), null);
    }

    private ExtractedQuestionResponse toQuestionResponse(ExtractedQuestion question) {
        return new ExtractedQuestionResponse(
                question.getId(), question.getQuestionNumber(), question.getLanguage(), question.getQuestion(),
                question.getOptions(), question.getCorrectAnswer(), question.getPageNumber(),
                question.getImagePath() != null, question.getGroupNumber(), question.getLayout(), question.getPrintColumn());
    }

    private ManuscriptProcessingResponse toResponse(ManuscriptProcessingTransaction transaction) {
        String programName = programMasterRepository.findById(transaction.getProgramId())
                .map(program -> program.getProgramName())
                .orElse(null);
        String subjectName = subjectMasterRepository.findById(transaction.getSubjectId())
                .map(subject -> subject.getSubjectName())
                .orElse(null);
        return new ManuscriptProcessingResponse(
                transaction.getTransactionId(), transaction.getProgramId(), programName,
                transaction.getSubjectId(), subjectName, transaction.getCode(), transaction.getProcessingDate(),
                transaction.getLanguage(), transaction.isImageCaptureEnabled(), transaction.isSectionedPaper(),
                transaction.getField1(), transaction.getField2(), transaction.getField3(),
                transaction.getField4(), transaction.getField5(), transaction.getOriginalFileName(),
                transaction.getStatus(), transaction.getFailureReason(), transaction.getTotalChunks(),
                transaction.getCompletedChunks(), transaction.getTotalPages(), transaction.getPagesProcessed(),
                transaction.getQuestionsFound(), transaction.getUploadedBy(), transaction.getPriority(),
                transaction.getPrioritizedBy(), transaction.getPrioritizedAt(), transaction.getProcessingStartedBy(),
                transaction.getProcessingStartedAt(), transaction.getCreatedAt(), transaction.isPreviewConfirmed(),
                transaction.getPreviewConfirmedBy(), transaction.getPreviewConfirmedAt());
    }

    public record PriorityUpdateRequest(int priority) {
    }

    public record PageTurn(Integer page, Integer degrees) {
    }

    public record PreviewSaveRequest(List<PageTurn> turns) {
    }

    /** {@code suggestions}: clockwise turn per page (null entries = unsure), null if not checked yet;
     * {@code turned}: pages have been turned before (the uploaded file is kept). */
    public record PreviewResponse(ManuscriptProcessingResponse manuscript, List<Integer> suggestions, boolean turned) {
    }
}
