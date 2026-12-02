package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.UploadLimits;
import com.qpaperqc.backend.application.jumbling.JumblingAnswerKeyService;
import com.qpaperqc.backend.web.dto.JumblingAnswerKeyStatusResponse;
import com.qpaperqc.backend.web.dto.JumblingAnswerKeyUploadResponse;
import com.qpaperqc.backend.web.dto.JumblingKeyGenerateRequest;
import com.qpaperqc.backend.web.dto.JumblingKeyGenerateResponse;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * Answer Keys: upload the master answer key CSV, generate each jumbled copy's own PDF key from the
 * mapping already computed by the accepted jumbling run. Same base path/RBAC as {@link
 * JumblingController}; kept as its own controller/service pair since it's a distinct sub-feature
 * with its own upload/download/generate lifecycle.
 */
@RestController
@RequestMapping("/api/v1/tenant/master-content")
@PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
public class JumblingAnswerKeyController {

    private final JumblingAnswerKeyService jumblingAnswerKeyService;

    public JumblingAnswerKeyController(JumblingAnswerKeyService jumblingAnswerKeyService) {
        this.jumblingAnswerKeyService = jumblingAnswerKeyService;
    }

    @GetMapping("/{transactionId}/jumbling/answer-key/template")
    public ResponseEntity<byte[]> downloadTemplate(@PathVariable String transactionId) {
        byte[] csv = jumblingAnswerKeyService.downloadTemplate(transactionId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType("text/csv"))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("answer-key-template.csv", StandardCharsets.UTF_8).build().toString())
                .body(csv);
    }

    @PostMapping("/{transactionId}/jumbling/answer-key/upload")
    public ResponseEntity<JumblingAnswerKeyUploadResponse> upload(@PathVariable String transactionId,
                                                                     @RequestParam("file") MultipartFile file,
                                                                     Authentication authentication) {
        UploadLimits.requireAtMost(file.getSize(), UploadLimits.MANUSCRIPT_MAX_BYTES);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(jumblingAnswerKeyService.uploadMasterKey(transactionId, file, authentication.getName()));
    }

    @GetMapping("/{transactionId}/jumbling/answer-key/latest")
    public ResponseEntity<JumblingAnswerKeyStatusResponse> latest(@PathVariable String transactionId) {
        return ResponseEntity.ok(jumblingAnswerKeyService.getLatestStatus(transactionId));
    }

    @PostMapping("/{transactionId}/jumbling/answer-key/generate")
    public ResponseEntity<JumblingKeyGenerateResponse> generate(@PathVariable String transactionId,
                                                                   @RequestBody JumblingKeyGenerateRequest request,
                                                                   Authentication authentication) {
        return ResponseEntity.ok(jumblingAnswerKeyService.generateKeys(transactionId, request, authentication.getName()));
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
