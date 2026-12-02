package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.UploadLimits;
import com.qpaperqc.backend.application.idml.IdmlImportService;
import com.qpaperqc.backend.web.dto.IdmlImportResponse;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

/**
 * Reads back a human-corrected IDML — the reverse of {@link
 * com.qpaperqc.backend.application.idml.IdmlExportService}. Two-step: {@code /preview} parses and
 * validates without persisting, {@code /confirm} re-submits the same file and persists it. Same
 * RBAC as Master Content Transfer / Export to IDML.
 */
@RestController
@RequestMapping("/api/v1/tenant/master-content")
@PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
public class IdmlImportController {

    private final IdmlImportService idmlImportService;

    public IdmlImportController(IdmlImportService idmlImportService) {
        this.idmlImportService = idmlImportService;
    }

    @PostMapping(value = "/{transactionId}/import-idml/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<IdmlImportResponse> preview(@PathVariable String transactionId,
                                                        @RequestParam("file") MultipartFile file,
                                                        @RequestParam(value = "images", required = false) List<MultipartFile> images,
                                                        @RequestParam(value = "frontCoverPageCount", defaultValue = "0") int frontCoverPageCount,
                                                        @RequestParam(value = "backCoverPageCount", defaultValue = "0") int backCoverPageCount) {
        requireWithinLimit(file, images);
        return ResponseEntity.ok(idmlImportService.preview(transactionId, file, images, frontCoverPageCount, backCoverPageCount));
    }

    @PostMapping(value = "/{transactionId}/import-idml/confirm", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<IdmlImportResponse> confirm(@PathVariable String transactionId,
                                                        @RequestParam("file") MultipartFile file,
                                                        @RequestParam(value = "images", required = false) List<MultipartFile> images,
                                                        @RequestParam(value = "frontCoverPageCount", defaultValue = "0") int frontCoverPageCount,
                                                        @RequestParam(value = "backCoverPageCount", defaultValue = "0") int backCoverPageCount,
                                                        Authentication authentication) {
        requireWithinLimit(file, images);
        return ResponseEntity.ok(idmlImportService.confirm(transactionId, file, images, frontCoverPageCount,
                backCoverPageCount, authentication.getName()));
    }

    /** The IDML package plus any linked images, together — same 40 MB as a manuscript. */
    private void requireWithinLimit(MultipartFile file, List<MultipartFile> images) {
        long total = file.getSize() + (images == null ? 0 : images.stream().mapToLong(MultipartFile::getSize).sum());
        UploadLimits.requireAtMost(total, UploadLimits.MANUSCRIPT_MAX_BYTES);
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

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Map<String, String>> handleTooLarge() {
        return ResponseEntity.badRequest().body(Map.of("error", "File is too large (max 40MB)"));
    }
}
