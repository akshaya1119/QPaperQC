package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.ErrorReportExportService;
import com.qpaperqc.backend.application.ErrorReportManuscriptSummary;
import com.qpaperqc.backend.application.ErrorReportService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ErrorReportRowProjection;
import com.qpaperqc.backend.web.dto.ErrorReportExportRequest;
import com.qpaperqc.backend.web.dto.ErrorReportManuscriptSummaryResponse;
import com.qpaperqc.backend.web.dto.ErrorReportRowResponse;
import jakarta.validation.Valid;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * Reports → "Error Report" — Administrator-only per explicit decision (unlike Manuscript Status,
 * this isn't scoped down for other roles, it's simply not exposed to them at all).
 *
 * <p>Two-step search, mirroring the Error Processing/Manuscript QC screens' own "search →
 * manuscript list → click one → detail" pattern: {@link #manuscripts} returns a summary row per
 * matching manuscript (with an error count and severity breakdown, not the individual errors);
 * {@link #search} returns the full flat error list, optionally narrowed to one exact manuscript via
 * {@code transactionId} once the operator has picked a row from the summary list. The frontend
 * decides whether the summary step is worth showing at all — a search matching exactly one
 * manuscript skips straight to its error detail.
 */
@RestController
@RequestMapping("/api/v1/tenant/reports/errors")
@PreAuthorize("hasRole('ADMINISTRATOR')")
public class ErrorReportController {

    private final ErrorReportService errorReportService;
    private final ErrorReportExportService errorReportExportService;

    public ErrorReportController(ErrorReportService errorReportService, ErrorReportExportService errorReportExportService) {
        this.errorReportService = errorReportService;
        this.errorReportExportService = errorReportExportService;
    }

    @GetMapping("/manuscripts")
    public List<ErrorReportManuscriptSummaryResponse> manuscripts(
            @RequestParam(required = false) UUID programId,
            @RequestParam(required = false) UUID subjectId,
            @RequestParam(required = false) String fileName,
            @RequestParam(required = false) LocalDate runFromDate,
            @RequestParam(required = false) LocalDate runToDate) {

        OffsetDateTime from = toStartOfDayUtc(runFromDate);
        OffsetDateTime to = toExclusiveEndOfDayUtc(runToDate);

        return errorReportService.searchManuscriptSummaries(programId, subjectId, fileName, from, to).stream()
                .map(this::toSummaryResponse)
                .toList();
    }

    @GetMapping
    public List<ErrorReportRowResponse> search(
            @RequestParam(required = false) UUID programId,
            @RequestParam(required = false) UUID subjectId,
            @RequestParam(required = false) String fileName,
            @RequestParam(required = false) LocalDate runFromDate,
            @RequestParam(required = false) LocalDate runToDate,
            @RequestParam(required = false) String transactionId) {

        OffsetDateTime from = toStartOfDayUtc(runFromDate);
        OffsetDateTime to = toExclusiveEndOfDayUtc(runToDate);

        return errorReportService.search(programId, subjectId, fileName, from, to, transactionId).stream()
                .map(this::toResponse)
                .toList();
    }

    @PostMapping("/export/excel")
    public ResponseEntity<byte[]> exportExcel(@Valid @RequestBody ErrorReportExportRequest request) {
        byte[] bytes = errorReportExportService.exportExcel(request);
        return fileResponse(bytes, request.manuscriptName(), "xlsx",
                MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"));
    }

    @PostMapping("/export/pdf")
    public ResponseEntity<byte[]> exportPdf(@Valid @RequestBody ErrorReportExportRequest request) {
        byte[] bytes = errorReportExportService.exportPdf(request);
        return fileResponse(bytes, request.manuscriptName(), "pdf", MediaType.APPLICATION_PDF);
    }

    private ResponseEntity<byte[]> fileResponse(byte[] bytes, String manuscriptName, String extension, MediaType mediaType) {
        String baseName = manuscriptName.contains(".") ? manuscriptName.substring(0, manuscriptName.lastIndexOf('.')) : manuscriptName;
        String filename = baseName + "-errors." + extension;
        return ResponseEntity.ok()
                .contentType(mediaType)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .body(bytes);
    }

    private OffsetDateTime toStartOfDayUtc(LocalDate date) {
        return date != null ? date.atStartOfDay(ZoneOffset.UTC).toOffsetDateTime() : null;
    }

    // Exclusive upper bound at the start of the day AFTER the given date, so the whole day is included.
    private OffsetDateTime toExclusiveEndOfDayUtc(LocalDate date) {
        return date != null ? date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toOffsetDateTime() : null;
    }

    private ErrorReportManuscriptSummaryResponse toSummaryResponse(ErrorReportManuscriptSummary s) {
        List<ErrorReportManuscriptSummaryResponse.SeverityCountResponse> breakdown = s.severityBreakdown().stream()
                .map(sc -> new ErrorReportManuscriptSummaryResponse.SeverityCountResponse(sc.severity(), sc.count()))
                .toList();
        return new ErrorReportManuscriptSummaryResponse(
                s.transactionId(), s.programName(), s.subjectName(), s.manuscriptName(), s.code(),
                s.runExecutedAt().atOffset(ZoneOffset.UTC), s.errorCount(), breakdown);
    }

    private ErrorReportRowResponse toResponse(ErrorReportRowProjection p) {
        String level = p.getQuestionNumber() == null ? "DOCUMENT" : "QUESTION";
        return new ErrorReportRowResponse(
                p.getTransactionId(), p.getProgramName(), p.getSubjectName(), p.getOriginalFileName(), p.getCode(),
                p.getRunExecutedAt().atOffset(ZoneOffset.UTC), level, p.getQuestionNumber(), p.getLanguage(),
                p.getRuleName(), p.getCategory(), p.getSeverity(), p.getDescription(), p.getDetectedText(),
                p.getSuggestedCorrection(),
                p.getStatus(), p.getPageNumber());
    }
}
