package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.UploadLimits;
import com.qpaperqc.backend.application.idml.CoverPageDesignService;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.CoverAdaptResponse;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.CoverImportFileResponse;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.CoverPageCountsRequest;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.CoverTemplateRequest;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.CoverTemplateResponse;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.CoverVariablesResponse;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.ManuscriptCoverRequest;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.ManuscriptCoverResponse;
import com.qpaperqc.backend.web.dto.CoverPageApiDtos.SavedCatchCoverSummary;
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
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * REST endpoints for designing, importing (PDF/IDML), storing, and reusing booklet front/back
 * cover pages across catches with automatic variable replacement.
 */
@RestController
@RequestMapping("/api/v1/tenant")
@PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR')")
public class CoverPageController {

    private final CoverPageDesignService coverPageDesignService;

    public CoverPageController(CoverPageDesignService coverPageDesignService) {
        this.coverPageDesignService = coverPageDesignService;
    }

    @GetMapping("/cover-pages/templates")
    public List<CoverTemplateResponse> listTemplates() {
        return coverPageDesignService.listTemplates();
    }

    @PostMapping("/cover-pages/templates")
    public CoverTemplateResponse createTemplate(@RequestBody CoverTemplateRequest request,
                                                Authentication authentication) {
        return coverPageDesignService.createTemplate(request, actor(authentication));
    }

    @PutMapping("/cover-pages/templates/{id}")
    public CoverTemplateResponse updateTemplate(@PathVariable UUID id,
                                                @RequestBody CoverTemplateRequest request,
                                                Authentication authentication) {
        return coverPageDesignService.updateTemplate(id, request, actor(authentication));
    }

    @DeleteMapping("/cover-pages/templates/{id}")
    public ResponseEntity<Void> deleteTemplate(@PathVariable UUID id) {
        coverPageDesignService.deleteTemplate(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/cover-pages/saved-designs")
    public List<SavedCatchCoverSummary> listSavedCatchDesigns(
            @RequestParam(value = "excludeTransactionId", required = false) String excludeTransactionId) {
        return coverPageDesignService.listSavedCatchDesigns(excludeTransactionId);
    }

    @GetMapping("/master-content/{transactionId}/cover-design")
    public ManuscriptCoverResponse getManuscriptCover(@PathVariable String transactionId) {
        return coverPageDesignService.getManuscriptCover(transactionId);
    }

    @GetMapping("/master-content/{transactionId}/cover-design/variables")
    public CoverVariablesResponse getCatchVariables(@PathVariable String transactionId) {
        return coverPageDesignService.getCatchVariables(transactionId);
    }

    @PostMapping(value = "/master-content/{transactionId}/cover-design/import-file",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public CoverImportFileResponse importCoverFromFile(
            @PathVariable String transactionId,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "target", defaultValue = "AUTO") String target,
            @RequestParam(value = "applyVariables", defaultValue = "false") boolean applyVariables,
            @RequestParam(value = "expectedFrontCount", defaultValue = "-1") int expectedFrontCount,
            @RequestParam(value = "expectedBackCount", defaultValue = "-1") int expectedBackCount,
            @RequestParam(value = "exactLayout", defaultValue = "false") boolean exactLayout) {
        UploadLimits.requireAtMost(file.getSize(), UploadLimits.MANUSCRIPT_MAX_BYTES);
        return coverPageDesignService.importCoverFromFile(
                transactionId, file, target, applyVariables, expectedFrontCount, expectedBackCount, exactLayout);
    }

    @PutMapping("/master-content/{transactionId}/cover-design/page-counts")
    public ManuscriptCoverResponse savePageCounts(@PathVariable String transactionId,
                                                  @RequestBody CoverPageCountsRequest request,
                                                  Authentication authentication) {
        return coverPageDesignService.savePageCounts(transactionId, request, actor(authentication));
    }

    @PostMapping("/master-content/{transactionId}/cover-design/apply-template/{templateId}")
    public CoverAdaptResponse applyTemplateForCatch(@PathVariable String transactionId,
                                                    @PathVariable UUID templateId) {
        return coverPageDesignService.applyTemplateForCatch(transactionId, templateId);
    }

    @PostMapping("/master-content/{transactionId}/cover-design/import-from/{sourceTransactionId}")
    public CoverAdaptResponse importFromCatch(@PathVariable String transactionId,
                                              @PathVariable String sourceTransactionId) {
        return coverPageDesignService.importFromCatch(transactionId, sourceTransactionId);
    }

    @PutMapping("/master-content/{transactionId}/cover-design")
    public ManuscriptCoverResponse saveManuscriptCover(@PathVariable String transactionId,
                                                       @RequestBody ManuscriptCoverRequest request,
                                                       Authentication authentication) {
        return coverPageDesignService.saveManuscriptCover(transactionId, request, actor(authentication));
    }

    @DeleteMapping("/master-content/{transactionId}/cover-design")
    public ResponseEntity<Void> deleteManuscriptCover(@PathVariable String transactionId) {
        coverPageDesignService.deleteManuscriptCover(transactionId);
        return ResponseEntity.noContent().build();
    }

    private static String actor(Authentication auth) {
        return auth != null && auth.getName() != null ? auth.getName() : "system";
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
