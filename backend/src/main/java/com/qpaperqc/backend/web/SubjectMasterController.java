package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.SubjectMasterService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.SubjectMaster;
import com.qpaperqc.backend.web.dto.SubjectMasterRequest;
import com.qpaperqc.backend.web.dto.SubjectMasterResponse;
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
@RequestMapping("/api/v1/tenant/subjects")
public class SubjectMasterController {

    private final SubjectMasterService subjectMasterService;

    public SubjectMasterController(SubjectMasterService subjectMasterService) {
        this.subjectMasterService = subjectMasterService;
    }

    @GetMapping
    public List<SubjectMasterResponse> list() {
        return subjectMasterService.list().stream().map(this::toResponse).toList();
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<SubjectMasterResponse> create(@Valid @RequestBody SubjectMasterRequest request,
                                                         Authentication authentication) {
        SubjectMaster created = subjectMasterService.create(request.subjectName(), authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(created));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<SubjectMasterResponse> update(@PathVariable UUID id,
                                                         @Valid @RequestBody SubjectMasterRequest request,
                                                         Authentication authentication) {
        SubjectMaster updated = subjectMasterService.update(id, request.subjectName(), authentication.getName());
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

    private SubjectMasterResponse toResponse(SubjectMaster subject) {
        return new SubjectMasterResponse(subject.getSubjectId(), subject.getSubjectName(),
                subject.getCreatedAt(), subject.getUpdatedAt());
    }
}
