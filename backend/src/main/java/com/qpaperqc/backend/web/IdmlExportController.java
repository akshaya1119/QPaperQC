package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.idml.IdmlExportService;
import com.qpaperqc.backend.web.dto.IdmlExportRequest;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.ExceptionHandler;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * Generates a real, populated IDML file from an already-transferred {@link
 * com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentBatch} and streams
 * it back — same RBAC and "generate fresh, never persist" shape as Master Content Transfer /
 * the Excel exports elsewhere in this app.
 */
@RestController
@RequestMapping("/api/v1/tenant/master-content")
@PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
public class IdmlExportController {

    private final IdmlExportService idmlExportService;

    public IdmlExportController(IdmlExportService idmlExportService) {
        this.idmlExportService = idmlExportService;
    }

    @PostMapping("/{transactionId}/export-idml")
    public ResponseEntity<byte[]> exportIdml(@PathVariable String transactionId,
                                              @RequestBody(required = false) IdmlExportRequest request,
                                              org.springframework.security.core.Authentication authentication) {
        String rowFormat = request != null ? request.rowFormat() : null;
        Double fontSize = request != null ? request.fontSize() : null;
        byte[] idmlBytes = idmlExportService.export(transactionId, rowFormat, fontSize,
                request != null ? request.columns() : null, request != null ? request.format() : null,
                request != null ? request.targetPages() : null,
                request != null ? request.resolvedLayout() : null,
                authentication != null ? authentication.getName() : null);

        String filename = transactionId + ".idml";
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename, StandardCharsets.UTF_8).build().toString())
                .body(idmlBytes);
    }

    /** "Check layout" on Export to IDML: how the paper would fall on pages at a font size — nothing is generated. */
    @PostMapping("/{transactionId}/export-idml/layout")
    public IdmlExportService.LayoutCheck checkLayout(@PathVariable String transactionId,
                                                     @RequestBody(required = false) IdmlExportRequest request) {
        return idmlExportService.checkLayout(transactionId, request != null ? request.rowFormat() : null,
                request != null ? request.fontSize() : null, request != null ? request.columns() : null,
                request != null ? request.format() : null, request != null ? request.targetPages() : null);
    }

    /** The live preview's data for the settings on the screen — nothing is generated or saved. */
    @PostMapping("/{transactionId}/export-idml/preview")
    public IdmlExportService.PreviewData preview(@PathVariable String transactionId,
                                                 @RequestBody(required = false) IdmlExportRequest request) {
        return idmlExportService.preview(transactionId, request != null ? request.rowFormat() : null,
                request != null ? request.fontSize() : null, request != null ? request.columns() : null,
                request != null ? request.format() : null, request != null ? request.targetPages() : null);
    }

    /** Swaps tall questions on overflowing pages with shorter questions on pages with spare space. */
    @PostMapping("/{transactionId}/export-idml/rebalance")
    public IdmlExportService.RebalanceResult rebalance(@PathVariable String transactionId,
                                                       @RequestBody(required = false) IdmlExportRequest request,
                                                       org.springframework.security.core.Authentication authentication) {
        return idmlExportService.rebalanceQuestions(transactionId, request != null ? request.rowFormat() : null,
                request != null ? request.fontSize() : null, request != null ? request.columns() : null,
                request != null ? request.format() : null, request != null ? request.targetPages() : null,
                authentication != null ? authentication.getName() : null);
    }

    /** Export to IDML's formatting: the paper's settings as last exported, and each question with its own. */
    @org.springframework.web.bind.annotation.GetMapping("/{transactionId}/export-idml/format")
    public IdmlExportService.FormatView format(@PathVariable String transactionId) {
        return idmlExportService.formatView(transactionId);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> handleConflict(IllegalStateException ex) {
        return ResponseEntity.status(409).body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Map<String, String>> handleNotFound(NoSuchElementException ex) {
        return ResponseEntity.status(404).body(Map.of("error", ex.getMessage()));
    }
}
