package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.SubjectRules;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.SubjectMasterRepository;
import com.qpaperqc.backend.application.jumbling.ExcelJumblingService;
import com.qpaperqc.backend.application.jumbling.JumblingAcceptService;
import com.qpaperqc.backend.application.jumbling.JumblingExportAssemblyService;
import com.qpaperqc.backend.application.jumbling.JumblingExportService;
import com.qpaperqc.backend.application.jumbling.JumblingQueryService;
import com.qpaperqc.backend.application.jumbling.PageAndQuestionReorderJumblingService;
import com.qpaperqc.backend.application.jumbling.PageQuestionAndOptionReorderJumblingService;
import com.qpaperqc.backend.application.jumbling.PageReorderJumblingService;
import com.qpaperqc.backend.web.dto.JumblingExportRequest;
import com.qpaperqc.backend.web.dto.JumblingExportStartRequest;
import com.qpaperqc.backend.web.dto.JumblingExportStartResponse;
import com.qpaperqc.backend.web.dto.JumblingGenerateRequest;
import com.qpaperqc.backend.web.dto.JumblingResponse;
import jakarta.validation.Valid;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * Question Jumbling Interface. Three logic types exist so far — {@link
 * PageReorderJumblingService#LOGIC_TYPE}, {@link PageAndQuestionReorderJumblingService#LOGIC_TYPE},
 * and {@link PageQuestionAndOptionReorderJumblingService#LOGIC_TYPE} — more are added one at a time
 * as the user defines them; {@code logicType} in the request is validated/dispatched here with a
 * plain if/else rather than a strategy/registry, since a registry for three implementations is
 * still not worth it.
 */
@RestController
@RequestMapping("/api/v1/tenant/master-content")
@PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
public class JumblingController {

    private final PageReorderJumblingService pageReorderJumblingService;
    private final PageAndQuestionReorderJumblingService pageAndQuestionReorderJumblingService;
    private final PageQuestionAndOptionReorderJumblingService pageQuestionAndOptionReorderJumblingService;
    private final ExcelJumblingService excelJumblingService;
    private final JumblingQueryService jumblingQueryService;
    private final JumblingExportService jumblingExportService;
    private final JumblingAcceptService jumblingAcceptService;
    private final JumblingExportAssemblyService jumblingExportAssemblyService;
    private final com.qpaperqc.backend.application.jumbling.JumblingExportDownloadService jumblingExportDownloadService;
    private final ManuscriptProcessingTransactionRepository transactionRepository;
    private final SubjectMasterRepository subjectMasterRepository;
    private final com.qpaperqc.backend.application.jumbling.JumblingContextResolver jumblingContextResolver;

    public JumblingController(PageReorderJumblingService pageReorderJumblingService,
                               PageAndQuestionReorderJumblingService pageAndQuestionReorderJumblingService,
                               PageQuestionAndOptionReorderJumblingService pageQuestionAndOptionReorderJumblingService,
                               ExcelJumblingService excelJumblingService,
                               JumblingQueryService jumblingQueryService,
                               JumblingExportService jumblingExportService,
                               JumblingAcceptService jumblingAcceptService,
                               JumblingExportAssemblyService jumblingExportAssemblyService,
                               ManuscriptProcessingTransactionRepository transactionRepository,
                               SubjectMasterRepository subjectMasterRepository,
                              com.qpaperqc.backend.application.jumbling.JumblingExportDownloadService jumblingExportDownloadService,
                              com.qpaperqc.backend.application.jumbling.JumblingContextResolver jumblingContextResolver) {
        this.jumblingContextResolver = jumblingContextResolver;
        this.excelJumblingService = excelJumblingService;
        this.pageReorderJumblingService = pageReorderJumblingService;
        this.pageAndQuestionReorderJumblingService = pageAndQuestionReorderJumblingService;
        this.pageQuestionAndOptionReorderJumblingService = pageQuestionAndOptionReorderJumblingService;
        this.jumblingQueryService = jumblingQueryService;
        this.jumblingExportService = jumblingExportService;
        this.jumblingAcceptService = jumblingAcceptService;
        this.jumblingExportAssemblyService = jumblingExportAssemblyService;
        this.jumblingExportDownloadService = jumblingExportDownloadService;
        this.transactionRepository = transactionRepository;
        this.subjectMasterRepository = subjectMasterRepository;
    }

    /**
     * Jumbling is not allowed on a manuscript whose Subject is "Multiple" until a logic for its
     * alternative language sections (which reuse question numbers) is decided — user's decision.
     */
    private void requireJumblingAllowed(String transactionId) {
        String subjectName = transactionRepository.findById(transactionId)
                .flatMap(t -> subjectMasterRepository.findById(t.getSubjectId()))
                .map(s -> s.getSubjectName())
                .orElse(null);
        if (SubjectRules.isMultiple(subjectName)) {
            throw new IllegalStateException("Jumbling is not available yet for manuscripts whose subject is \""
                    + subjectName + "\".");
        }
    }

    @PostMapping("/{transactionId}/jumbling/generate")
    public ResponseEntity<JumblingResponse> generate(@PathVariable String transactionId,
                                                       @RequestBody JumblingGenerateRequest request,
                                                       Authentication authentication) {
        requireJumblingAllowed(transactionId);
        if ((PageAndQuestionReorderJumblingService.LOGIC_TYPE.equals(request.logicType())
                || PageQuestionAndOptionReorderJumblingService.LOGIC_TYPE.equals(request.logicType()))
                && jumblingContextResolver.isTwoColumn(transactionId)) {
            throw new IllegalArgumentException("This paper is in two columns: reordering questions within a page could leave a "
                    + "page that no longer fits its columns. Use \"Reordering of Pages\" or \"As Per Excel\".");
        }
        JumblingResponse response;
        if (PageReorderJumblingService.LOGIC_TYPE.equals(request.logicType())) {
            response = pageReorderJumblingService.generate(
                    transactionId, request.positions(), request.copyCount(), authentication.getName());
        } else if (PageAndQuestionReorderJumblingService.LOGIC_TYPE.equals(request.logicType())) {
            if (request.questionPositions() == null || request.questionPositions().isEmpty()) {
                throw new IllegalArgumentException("questionPositions is required for " + request.logicType());
            }
            response = pageAndQuestionReorderJumblingService.generate(transactionId, request.positions(),
                    request.questionPositions(), request.copyCount(), authentication.getName());
        } else if (PageQuestionAndOptionReorderJumblingService.LOGIC_TYPE.equals(request.logicType())) {
            if (request.questionPositions() == null || request.questionPositions().isEmpty()) {
                throw new IllegalArgumentException("questionPositions is required for " + request.logicType());
            }
            if (request.optionPositions() == null || request.optionPositions().isEmpty()) {
                throw new IllegalArgumentException("optionPositions is required for " + request.logicType());
            }
            response = pageQuestionAndOptionReorderJumblingService.generate(transactionId, request.positions(),
                    request.questionPositions(), request.optionPositions(), request.copyCount(), authentication.getName());
        } else {
            throw new IllegalArgumentException("Unsupported logicType: " + request.logicType());
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    /** "As Per Excel" — the sets come from an uploaded jumble chart instead of typed rules. */
    @PostMapping(value = "/{transactionId}/jumbling/generate-from-excel", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<JumblingResponse> generateFromExcel(@PathVariable String transactionId,
                                                                @org.springframework.web.bind.annotation.RequestParam("file")
                                                                org.springframework.web.multipart.MultipartFile file,
                                                                @org.springframework.web.bind.annotation.RequestParam(value = "optionPositions", required = false)
                                                                String optionPositions,
                                                                Authentication authentication) throws java.io.IOException {
        requireJumblingAllowed(transactionId);
        if (file.isEmpty()) {
            throw new IllegalArgumentException("The uploaded file is empty.");
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(excelJumblingService.generate(transactionId, file.getBytes(), letters(optionPositions),
                        authentication.getName()));
    }

    /** "B, c ,D" -> [B, C, D]; null/blank -> empty. */
    private static java.util.List<String> letters(String csv) {
        if (csv == null || csv.isBlank()) {
            return java.util.List.of();
        }
        return java.util.Arrays.stream(csv.split(",")).map(String::trim).filter(x -> !x.isEmpty())
                .map(x -> x.toUpperCase(java.util.Locale.ROOT)).toList();
    }

    /**
     * What the Jumbling screen needs to check a rule as it is typed: how many content pages (and
     * whether the last may move), the most questions on a page, the options per question — and,
     * for the user, why the last page may or may not move.
     */
    public record JumblingSetup(int contentPages, boolean lastPageMovable, String lastPageNote,
                                int maxQuestionsPerPage, int optionCount, boolean twoColumns) {
    }

    @GetMapping("/{transactionId}/jumbling/setup")
    public JumblingSetup setup(@PathVariable String transactionId) {
        com.qpaperqc.backend.application.jumbling.JumblingContextResolver.Context ctx =
                jumblingContextResolver.resolveForGenerate(transactionId);
        return new JumblingSetup(ctx.contentPages(), ctx.lastPageMovable(), ctx.lastPageNote(),
                ctx.questionsPerPage(), ctx.maxOptionLabels().size(), jumblingContextResolver.isTwoColumn(transactionId));
    }

    @GetMapping("/{transactionId}/jumbling/latest")
    public ResponseEntity<JumblingResponse> latest(@PathVariable String transactionId) {
        return ResponseEntity.ok(jumblingQueryService.getLatest(transactionId));
    }

    @PostMapping("/{transactionId}/jumbling/accept")
    public ResponseEntity<Void> accept(@PathVariable String transactionId, Authentication authentication) {
        requireJumblingAllowed(transactionId);
        jumblingAcceptService.accept(transactionId, authentication.getName());
        return ResponseEntity.ok().build();
    }

    @PostMapping("/{transactionId}/jumbling/export/start")
    public ResponseEntity<JumblingExportStartResponse> startExport(@PathVariable String transactionId,
                                                                     @RequestBody JumblingExportStartRequest request,
                                                                     Authentication authentication) {
        requireJumblingAllowed(transactionId);
        return ResponseEntity.ok(jumblingExportAssemblyService.startExport(transactionId, request, authentication.getName()));
    }

    /** The latest export of this manuscript's jumbled copies — for the download buttons. */
    @GetMapping("/{transactionId}/jumbling/export/latest")
    public ResponseEntity<com.qpaperqc.backend.application.jumbling.JumblingExportDownloadService.ExportSummary> latestExport(
            @PathVariable String transactionId) {
        return jumblingExportDownloadService.latest(transactionId)
                .map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.noContent().build());
    }

    /** One jumbled copy's IDML file. */
    @GetMapping("/{transactionId}/jumbling/export/copies/{copyId}/file")
    public ResponseEntity<byte[]> downloadCopy(@PathVariable String transactionId, @PathVariable java.util.UUID copyId) {
        return download(jumblingExportDownloadService.copy(transactionId, copyId), MediaType.APPLICATION_OCTET_STREAM);
    }

    /** Every saved copy of an export, as one ZIP. */
    @GetMapping("/{transactionId}/jumbling/export/batches/{batchId}/zip")
    public ResponseEntity<byte[]> downloadAllCopies(@PathVariable String transactionId, @PathVariable java.util.UUID batchId) {
        return download(jumblingExportDownloadService.zip(transactionId, batchId), MediaType.parseMediaType("application/zip"));
    }

    private static ResponseEntity<byte[]> download(
            com.qpaperqc.backend.application.jumbling.JumblingExportDownloadService.DownloadFile file, MediaType type) {
        return ResponseEntity.ok()
                .contentType(type)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.filename(), StandardCharsets.UTF_8).build().toString())
                .body(file.bytes());
    }

    @PostMapping("/jumbling/export/excel")
    public ResponseEntity<byte[]> exportExcel(@Valid @RequestBody JumblingExportRequest request) {
        byte[] bytes = jumblingExportService.exportExcel(request);
        return fileResponse(bytes, request.manuscriptName(), "xlsx",
                MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
    }

    @PostMapping("/jumbling/export/pdf")
    public ResponseEntity<byte[]> exportPdf(@Valid @RequestBody JumblingExportRequest request) {
        byte[] bytes = jumblingExportService.exportPdf(request);
        return fileResponse(bytes, request.manuscriptName(), "pdf", MediaType.APPLICATION_PDF);
    }

    private ResponseEntity<byte[]> fileResponse(byte[] bytes, String manuscriptName, String extension, MediaType mediaType) {
        String baseName = manuscriptName.contains(".") ? manuscriptName.substring(0, manuscriptName.lastIndexOf('.')) : manuscriptName;
        String filename = baseName + "-jumbling." + extension;
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .body(bytes);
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
    public ResponseEntity<Map<String, String>> handleNotFound(NoSuchElementException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", ex.getMessage()));
    }
}
