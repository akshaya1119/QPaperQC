package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.PaperConfigMasterService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PaperConfigMaster;
import com.qpaperqc.backend.web.dto.PaperConfigMasterRequest;
import com.qpaperqc.backend.web.dto.PaperConfigMasterResponse;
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
@RequestMapping("/api/v1/tenant/paper-configs")
public class PaperConfigMasterController {

    private final PaperConfigMasterService paperConfigMasterService;

    public PaperConfigMasterController(PaperConfigMasterService paperConfigMasterService) {
        this.paperConfigMasterService = paperConfigMasterService;
    }

    @GetMapping
    public List<PaperConfigMasterResponse> list() {
        return paperConfigMasterService.list().stream().map(this::toResponse).toList();
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<PaperConfigMasterResponse> create(@Valid @RequestBody PaperConfigMasterRequest request,
                                                              Authentication authentication) {
        PaperConfigMaster created = paperConfigMasterService.create(
                request.code(), request.configName(), request.numberOfQuestions(), request.numberOfOptions(),
                request.paperType(), request.field1(), request.field2(), authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(created));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<PaperConfigMasterResponse> update(@PathVariable UUID id,
                                                              @Valid @RequestBody PaperConfigMasterRequest request,
                                                              Authentication authentication) {
        PaperConfigMaster updated = paperConfigMasterService.update(
                id, request.code(), request.configName(), request.numberOfQuestions(), request.numberOfOptions(),
                request.paperType(), request.field1(), request.field2(), authentication.getName());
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

    private PaperConfigMasterResponse toResponse(PaperConfigMaster config) {
        return new PaperConfigMasterResponse(
                config.getPaperConfigId(),
                config.getCode(),
                config.getConfigName(),
                config.getNumberOfQuestions(),
                config.getNumberOfOptions(),
                config.getPaperType(),
                config.getField1(),
                config.getField2(),
                config.getCreatedAt(),
                config.getUpdatedAt());
    }
}
