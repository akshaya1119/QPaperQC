package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.ManuscriptProcessingService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.web.dto.IntegrationManuscriptResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * External integration surface for step 1 (Receiving Manuscript) — a customer's own software can
 * push manuscripts in here directly instead of a person using the internal Receiving Manuscript
 * screen, then steps 2 (Defining Priority) and 3 (Digital Typing) continue in QPaperQC as normal.
 * Authenticated by {@link com.qpaperqc.backend.infrastructure.security.ApiKeyAuthenticationFilter}
 * (a per-tenant API key in the X-API-Key header) rather than the usual JWT/role login — there is
 * no user session here, so no {@code @PreAuthorize} role check applies to this path.
 */
@RestController
@RequestMapping("/api/v1/integration/manuscripts")
public class IntegrationManuscriptController {

    private final ManuscriptProcessingService manuscriptProcessingService;

    public IntegrationManuscriptController(ManuscriptProcessingService manuscriptProcessingService) {
        this.manuscriptProcessingService = manuscriptProcessingService;
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<IntegrationManuscriptResponse> receive(
            @RequestParam String programCode,
            @RequestParam String subject,
            @RequestParam String code,
            @RequestParam LocalDate processingDate,
            @RequestParam(required = false) String language,
            @RequestParam(required = false) String field1,
            @RequestParam(required = false) String field2,
            @RequestParam(required = false) String field3,
            @RequestParam(required = false) String field4,
            @RequestParam(required = false) String field5,
            @RequestParam(required = false) String paperLayout,
            @RequestParam("file") MultipartFile file) {
        ManuscriptProcessingTransaction created = manuscriptProcessingService.receiveViaIntegration(
                programCode, subject, code, processingDate, language, field1, field2, field3, field4, field5,
                isSectioned(paperLayout), file);

        return ResponseEntity.status(HttpStatus.CREATED).body(
                new IntegrationManuscriptResponse(created.getTransactionId(), created.getStatus(), created.getCreatedAt()));
    }

    /**
     * Optional, added after the API was first published: absent or blank means NORMAL, so existing
     * callers keep working unchanged. A value that isn't NORMAL or SECTIONED is rejected rather than
     * silently treated as NORMAL — a typo must not quietly change how a paper is read.
     */
    private static boolean isSectioned(String paperLayout) {
        if (paperLayout == null || paperLayout.isBlank()) {
            return false;
        }
        return switch (paperLayout.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "NORMAL" -> false;
            case "SECTIONED" -> true;
            default -> throw new IllegalArgumentException(
                    "paperLayout must be NORMAL or SECTIONED (or left out for NORMAL), not \"" + paperLayout + "\"");
        };
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Void> handleNotFound() {
        return ResponseEntity.notFound().build();
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, String>> handleTooLarge() {
        return ResponseEntity.badRequest().body(Map.of("error", "File is too large (max 40MB)"));
    }
}
