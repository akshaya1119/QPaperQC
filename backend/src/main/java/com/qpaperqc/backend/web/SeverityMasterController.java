package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.SeverityMasterService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.SeverityMaster;
import com.qpaperqc.backend.web.dto.SeverityMasterRequest;
import com.qpaperqc.backend.web.dto.SeverityMasterResponse;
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

@RestController
@RequestMapping("/api/v1/tenant/severities")
public class SeverityMasterController {

    private final SeverityMasterService severityMasterService;

    public SeverityMasterController(SeverityMasterService severityMasterService) {
        this.severityMasterService = severityMasterService;
    }

    @GetMapping
    public List<SeverityMasterResponse> list() {
        return severityMasterService.list().stream().map(this::toResponse).toList();
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<SeverityMasterResponse> create(@Valid @RequestBody SeverityMasterRequest request,
                                                          Authentication authentication) {
        SeverityMaster created = severityMasterService.create(request.severityName(), request.rank(), authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(created));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<SeverityMasterResponse> update(@PathVariable UUID id,
                                                          @Valid @RequestBody SeverityMasterRequest request,
                                                          Authentication authentication) {
        SeverityMaster updated = severityMasterService.update(id, request.severityName(), request.rank(), authentication.getName());
        return ResponseEntity.ok(toResponse(updated));
    }

    @ExceptionHandler(NoSuchElementException.class)
    public ResponseEntity<Void> handleNotFound() {
        return ResponseEntity.notFound().build();
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }

    private SeverityMasterResponse toResponse(SeverityMaster severity) {
        return new SeverityMasterResponse(severity.getSeverityId(), severity.getSeverityName(), severity.getRank(),
                severity.getCreatedAt(), severity.getUpdatedAt());
    }
}
