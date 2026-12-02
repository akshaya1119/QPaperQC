package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.ai.AiUsageReportService;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.Map;

/** Reports → AI Usage — Administrators only. */
@RestController
@RequestMapping("/api/v1/tenant/reports/ai-usage")
@PreAuthorize("hasRole('ADMINISTRATOR')")
public class AiUsageReportController {

    private final AiUsageReportService reportService;

    public AiUsageReportController(AiUsageReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping
    /** {@code from} / {@code to}: date and time in India time ("2026-11-03T10:00"), To not included. */
    public AiUsageReportService.Report report(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime from,
                                              @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime to) {
        return reportService.report(from, to);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.badRequest().body(Map.of("error", ex.getMessage()));
    }
}
