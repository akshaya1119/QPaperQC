package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.PageCountMasterService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PageCountMaster;
import com.qpaperqc.backend.web.dto.PageCountMasterRequest;
import com.qpaperqc.backend.web.dto.PageCountMasterResponse;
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
@RequestMapping("/api/v1/tenant/page-counts")
public class PageCountMasterController {

    private final PageCountMasterService pageCountMasterService;

    public PageCountMasterController(PageCountMasterService pageCountMasterService) {
        this.pageCountMasterService = pageCountMasterService;
    }

    @GetMapping
    public List<PageCountMasterResponse> list() {
        return pageCountMasterService.list().stream().map(this::toResponse).toList();
    }

    @PostMapping
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<PageCountMasterResponse> create(@Valid @RequestBody PageCountMasterRequest request,
                                                           Authentication authentication) {
        PageCountMaster created = pageCountMasterService.create(
                request.numberOfQuestions(), request.paperType(), request.expectedPages(), request.questionsPerPage(),
                request.templateFilePathOneRow(), request.templateFilePathTwoRow(), request.pagePattern(), authentication.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(toResponse(created));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMINISTRATOR')")
    public ResponseEntity<PageCountMasterResponse> update(@PathVariable UUID id,
                                                           @Valid @RequestBody PageCountMasterRequest request,
                                                           Authentication authentication) {
        PageCountMaster updated = pageCountMasterService.update(
                id, request.numberOfQuestions(), request.paperType(), request.expectedPages(), request.questionsPerPage(),
                request.templateFilePathOneRow(), request.templateFilePathTwoRow(), request.pagePattern(), authentication.getName());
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

    private PageCountMasterResponse toResponse(PageCountMaster pageCount) {
        return new PageCountMasterResponse(
                pageCount.getId(),
                pageCount.getNumberOfQuestions(),
                pageCount.getPaperType(),
                pageCount.getExpectedPages(),
                pageCount.getQuestionsPerPage(),
                pageCount.getTemplateFilePathOneRow(),
                pageCount.getTemplateFilePathTwoRow(),
                pageCount.getPagePattern(),
                pageCount.getCreatedAt(),
                pageCount.getUpdatedAt());
    }
}
