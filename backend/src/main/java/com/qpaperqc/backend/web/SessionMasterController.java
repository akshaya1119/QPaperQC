package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.SessionMasterService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.SessionMaster;
import com.qpaperqc.backend.web.dto.SessionMasterRequest;
import com.qpaperqc.backend.web.dto.SessionMasterResponse;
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
@RequestMapping("/api/v1/tenant/sessions")
public class SessionMasterController {

    private final SessionMasterService sessionMasterService;

    public SessionMasterController(SessionMasterService sessionMasterService) {
        this.sessionMasterService = sessionMasterService;
    }

    @GetMapping
    public List<SessionMasterResponse> list() {
        return sessionMasterService.list().stream().map(this::toResponse).toList();
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<SessionMasterResponse> create(@Valid @RequestBody SessionMasterRequest request,
                                                          Authentication authentication) {
        SessionMaster created = sessionMasterService.create(
                request.sessionName(), request.startDate(), request.endDate(), authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(created));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<SessionMasterResponse> update(@PathVariable UUID id,
                                                          @Valid @RequestBody SessionMasterRequest request,
                                                          Authentication authentication) {
        SessionMaster updated = sessionMasterService.update(
                id, request.sessionName(), request.startDate(), request.endDate(), authentication.getName());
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

    private SessionMasterResponse toResponse(SessionMaster session) {
        return new SessionMasterResponse(
                session.getSessionId(),
                session.getSessionName(),
                session.getStartDate(),
                session.getEndDate(),
                session.getCreatedAt(),
                session.getUpdatedAt());
    }
}
