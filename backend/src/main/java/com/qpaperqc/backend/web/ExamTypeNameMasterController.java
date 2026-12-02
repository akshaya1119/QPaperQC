package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.ExamTypeNameMasterService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExamTypeNameMaster;
import com.qpaperqc.backend.web.dto.ExamTypeNameRequest;
import com.qpaperqc.backend.web.dto.ExamTypeNameResponse;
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
@RequestMapping("/api/v1/tenant/exam-type-names")
public class ExamTypeNameMasterController {

    private final ExamTypeNameMasterService examTypeNameMasterService;

    public ExamTypeNameMasterController(ExamTypeNameMasterService examTypeNameMasterService) {
        this.examTypeNameMasterService = examTypeNameMasterService;
    }

    @GetMapping
    public List<ExamTypeNameResponse> list() {
        return examTypeNameMasterService.list().stream().map(this::toResponse).toList();
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<ExamTypeNameResponse> create(@Valid @RequestBody ExamTypeNameRequest request,
                                                         Authentication authentication) {
        ExamTypeNameMaster created = examTypeNameMasterService.create(request.name(), authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(created));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<ExamTypeNameResponse> update(@PathVariable UUID id, @Valid @RequestBody ExamTypeNameRequest request,
                                                         Authentication authentication) {
        ExamTypeNameMaster updated = examTypeNameMasterService.update(id, request.name(), authentication.getName());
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

    private ExamTypeNameResponse toResponse(ExamTypeNameMaster examTypeName) {
        return new ExamTypeNameResponse(
                examTypeName.getExamTypeNameId(),
                examTypeName.getName(),
                examTypeName.getCreatedAt(),
                examTypeName.getUpdatedAt());
    }
}
