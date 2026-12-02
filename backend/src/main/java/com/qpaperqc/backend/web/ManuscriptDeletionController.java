package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.ManuscriptDeletionService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.NoSuchElementException;

/** Permanently delete one manuscript and all its data — Administrators only, password required. */
@RestController
@RequestMapping("/api/v1/tenant/manuscript-deletion")
public class ManuscriptDeletionController {

    private final ManuscriptDeletionService service;

    public ManuscriptDeletionController(ManuscriptDeletionService service) {
        this.service = service;
    }

    public record DeleteRequest(String password) {}

    /** Whether this system has the feature switched on (the screen hides the button if not). */
    @GetMapping("/status")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public Map<String, Boolean> status() {
        return Map.of("enabled", service.isEnabled());
    }

    @PostMapping("/{transactionId}")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<?> delete(@PathVariable String transactionId,
                                    @RequestBody DeleteRequest request,
                                    Authentication authentication) {
        try {
            return ResponseEntity.ok(service.delete(transactionId, request.password(), authentication.getName()));
        } catch (ManuscriptDeletionService.DeletionRefusedException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", e.getMessage()));
        } catch (NoSuchElementException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", e.getMessage()));
        }
    }
}
