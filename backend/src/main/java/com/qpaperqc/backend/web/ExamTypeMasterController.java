package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.ExamTypeMasterService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExamTypeMaster;
import com.qpaperqc.backend.web.dto.CreateExamTypeRequest;
import com.qpaperqc.backend.web.dto.ExamTypeResponse;
import com.qpaperqc.backend.web.dto.UpdateExamTypeRequest;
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
@RequestMapping("/api/v1/tenant/exam-types")
public class ExamTypeMasterController {

    private final ExamTypeMasterService examTypeMasterService;

    public ExamTypeMasterController(ExamTypeMasterService examTypeMasterService) {
        this.examTypeMasterService = examTypeMasterService;
    }

    @GetMapping
    public List<ExamTypeResponse> list() {
        return examTypeMasterService.list().stream().map(this::toResponse).toList();
    }

    @GetMapping("/{id}")
    public ResponseEntity<ExamTypeResponse> get(@PathVariable UUID id) {
        return ResponseEntity.ok(toResponse(examTypeMasterService.get(id)));
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<ExamTypeResponse> create(@Valid @RequestBody CreateExamTypeRequest request,
                                                     Authentication authentication) {
        ExamTypeMaster created = examTypeMasterService.create(request, authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(created));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<ExamTypeResponse> update(@PathVariable UUID id, @Valid @RequestBody UpdateExamTypeRequest request,
                                                     Authentication authentication) {
        ExamTypeMaster updated = examTypeMasterService.update(id, request, authentication.getName());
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

    private ExamTypeResponse toResponse(ExamTypeMaster examType) {
        return new ExamTypeResponse(
                examType.getExamTypeId(),
                examType.getExamTypeName(),
                examType.getDurationMinutes(),
                examType.getMarkingScheme(),
                examType.getNegativeMarking(),
                examType.getCreatedAt(),
                examType.getUpdatedAt());
    }
}
