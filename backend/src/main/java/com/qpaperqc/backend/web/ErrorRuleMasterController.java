package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.ErrorRuleMasterService;
import com.qpaperqc.backend.application.qc.QcRuleProcessor;
import com.qpaperqc.backend.application.qc.QcRuleProcessorRegistry;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ErrorRuleMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.SeverityMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.SeverityMasterRepository;
import com.qpaperqc.backend.web.dto.ErrorRuleMasterRequest;
import com.qpaperqc.backend.web.dto.ErrorRuleMasterResponse;
import jakarta.validation.Valid;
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
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

/**
 * design spec §3's "Create &amp; Edit QC Rules" row is stricter than the general Masters row:
 * Administrator Full Control, Operator/Reviewer Read-Only, but Management has <em>no</em> access
 * at all (unlike general masters, where Management is read-only) — so unlike most other master
 * controllers, the list endpoint here needs its own explicit role check rather than relying on
 * the blanket tenant-role gate in SecurityConfig.
 */
@RestController
@RequestMapping("/api/v1/tenant/error-rules")
public class ErrorRuleMasterController {

    private final ErrorRuleMasterService errorRuleMasterService;
    private final SeverityMasterRepository severityMasterRepository;
    private final QcRuleProcessorRegistry processorRegistry;

    public ErrorRuleMasterController(ErrorRuleMasterService errorRuleMasterService,
                                      SeverityMasterRepository severityMasterRepository,
                                      QcRuleProcessorRegistry processorRegistry) {
        this.errorRuleMasterService = errorRuleMasterService;
        this.severityMasterRepository = severityMasterRepository;
        this.processorRegistry = processorRegistry;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('ADMINISTRATOR', 'OPERATOR', 'REVIEWER')")
    public List<ErrorRuleMasterResponse> list() {
        return errorRuleMasterService.list().stream().map(this::toResponse).toList();
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<ErrorRuleMasterResponse> create(@Valid @RequestBody ErrorRuleMasterRequest request,
                                                            Authentication authentication) {
        ErrorRuleMaster created = errorRuleMasterService.create(
                request.ruleName(), request.description(), request.severityId(), request.displayOrder(), authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(created));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<ErrorRuleMasterResponse> update(@PathVariable UUID id,
                                                            @Valid @RequestBody ErrorRuleMasterRequest request,
                                                            Authentication authentication) {
        ErrorRuleMaster updated = errorRuleMasterService.update(
                id, request.ruleName(), request.description(), request.severityId(), request.displayOrder(), authentication.getName());
        return ResponseEntity.ok(toResponse(updated));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Void> handleNotFound() {
        return ResponseEntity.notFound().build();
    }

    private ErrorRuleMasterResponse toResponse(ErrorRuleMaster rule) {
        SeverityMaster severity = rule.getSeverityId() != null
                ? severityMasterRepository.findById(rule.getSeverityId()).orElse(null)
                : null;
        boolean supportsVisual = processorRegistry.find(rule.getRuleName())
                .map(p -> p.supportsVisualVerification())
                .orElse(false);
        boolean requiresParameter = processorRegistry.find(rule.getRuleName())
                .map(QcRuleProcessor::requiresParameter)
                .orElse(false);
        String howItWorks = processorRegistry.find(rule.getRuleName())
                .map(QcRuleProcessor::explanation)
                .orElse(null);
        return new ErrorRuleMasterResponse(
                rule.getRuleId(),
                rule.getRuleName(),
                rule.getDescription(),
                rule.getSeverityId(),
                severity != null ? severity.getSeverityName() : null,
                severity != null ? severity.getRank() : null,
                rule.getDisplayOrder(),
                requiresParameter,
                supportsVisual,
                howItWorks,
                rule.getCreatedAt(),
                rule.getUpdatedAt());
    }
}
