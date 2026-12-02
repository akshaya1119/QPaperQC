package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.JumblingMasterService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingMaster;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.util.Map;

/** Jumbling Master — everyone with Masters access can read it; only an Administrator changes it. */
@RestController
@RequestMapping("/api/v1/tenant/jumbling-master")
public class JumblingMasterController {

    private final JumblingMasterService jumblingMasterService;

    public JumblingMasterController(JumblingMasterService jumblingMasterService) {
        this.jumblingMasterService = jumblingMasterService;
    }

    public record JumblingMasterResponse(int lastPageFillPercent, OffsetDateTime updatedAt, String updatedBy) {
    }

    public record JumblingMasterRequest(Integer lastPageFillPercent) {
    }

    @GetMapping
    public JumblingMasterResponse get() {
        return toResponse(jumblingMasterService.get());
    }

    @PutMapping
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public JumblingMasterResponse update(@RequestBody JumblingMasterRequest request, Authentication authentication) {
        if (request == null || request.lastPageFillPercent() == null) {
            throw new IllegalArgumentException("Last page fill % is required");
        }
        return toResponse(jumblingMasterService.update(request.lastPageFillPercent(), authentication.getName()));
    }

    private JumblingMasterResponse toResponse(JumblingMaster settings) {
        return new JumblingMasterResponse(settings.getLastPageFillPercent(), settings.getUpdatedAt(), settings.getUpdatedBy());
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }
}
