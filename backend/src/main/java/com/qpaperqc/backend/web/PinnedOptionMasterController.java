package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.PinnedOptionMasterService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PinnedOptionMaster;
import com.qpaperqc.backend.web.dto.PinnedOptionMasterRequest;
import com.qpaperqc.backend.web.dto.PinnedOptionMasterResponse;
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
@RequestMapping("/api/v1/tenant/pinned-options")
public class PinnedOptionMasterController {

    private final PinnedOptionMasterService pinnedOptionMasterService;

    public PinnedOptionMasterController(PinnedOptionMasterService pinnedOptionMasterService) {
        this.pinnedOptionMasterService = pinnedOptionMasterService;
    }

    @GetMapping
    public List<PinnedOptionMasterResponse> list() {
        return pinnedOptionMasterService.list().stream().map(this::toResponse).toList();
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<PinnedOptionMasterResponse> create(@Valid @RequestBody PinnedOptionMasterRequest request,
                                                              Authentication authentication) {
        PinnedOptionMaster created = pinnedOptionMasterService.create(
                request.optionText(), request.position(), request.language(), authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(created));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<PinnedOptionMasterResponse> update(@PathVariable UUID id,
                                                              @Valid @RequestBody PinnedOptionMasterRequest request,
                                                              Authentication authentication) {
        PinnedOptionMaster updated = pinnedOptionMasterService.update(
                id, request.optionText(), request.position(), request.language(), authentication.getName());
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

    private PinnedOptionMasterResponse toResponse(PinnedOptionMaster pinnedOption) {
        return new PinnedOptionMasterResponse(
                pinnedOption.getPinnedOptionId(),
                pinnedOption.getOptionText(),
                pinnedOption.getPosition(),
                pinnedOption.getLanguage(),
                pinnedOption.getCreatedAt(),
                pinnedOption.getUpdatedAt());
    }
}
