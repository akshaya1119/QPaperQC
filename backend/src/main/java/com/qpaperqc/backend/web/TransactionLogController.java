package com.qpaperqc.backend.web;

import com.qpaperqc.backend.application.TransactionLogService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.TransactionLog;
import com.qpaperqc.backend.web.dto.TransactionLogResponse;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenant/transaction-logs")
@PreAuthorize("hasRole('ADMINISTRATOR')")
public class TransactionLogController {

    private final TransactionLogService transactionLogService;

    public TransactionLogController(TransactionLogService transactionLogService) {
        this.transactionLogService = transactionLogService;
    }

    @GetMapping
    public List<TransactionLogResponse> search(
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate,
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) String recordId,
            @RequestParam(required = false) String beforeText,
            @RequestParam(required = false) String afterText) {

        OffsetDateTime from = fromDate != null ? fromDate.atStartOfDay(ZoneOffset.UTC).toOffsetDateTime() : null;
        // Exclusive upper bound at the start of the day AFTER toDate, so the whole toDate day is included.
        OffsetDateTime to = toDate != null ? toDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toOffsetDateTime() : null;

        return transactionLogService.search(from, to, username, entityType, recordId, beforeText, afterText)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    /** The log one page at a time, so a large log never has to load into the browser at once. */
    @GetMapping("/page")
    public TransactionLogPageResponse searchPage(
            @RequestParam(required = false) LocalDate fromDate,
            @RequestParam(required = false) LocalDate toDate,
            @RequestParam(required = false) String username,
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) String recordId,
            @RequestParam(required = false) String beforeText,
            @RequestParam(required = false) String afterText,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {

        OffsetDateTime from = fromDate != null ? fromDate.atStartOfDay(ZoneOffset.UTC).toOffsetDateTime() : null;
        OffsetDateTime to = toDate != null ? toDate.plusDays(1).atStartOfDay(ZoneOffset.UTC).toOffsetDateTime() : null;

        var result = transactionLogService.searchPage(from, to, username, entityType, recordId, beforeText, afterText, page, size);
        return new TransactionLogPageResponse(
                result.getContent().stream().map(this::toResponse).toList(),
                result.getNumber(), result.getSize(), result.getTotalElements(), result.getTotalPages());
    }

    public record TransactionLogPageResponse(List<TransactionLogResponse> items, int page, int size,
                                             long totalElements, int totalPages) {}

    private TransactionLogResponse toResponse(TransactionLog log) {
        return new TransactionLogResponse(
                log.getId(),
                log.getEntityType(),
                log.getRecordId(),
                log.getChangeType(),
                log.getBeforeData(),
                log.getAfterData(),
                log.getChangedByUsername(),
                log.getChangedAt());
    }
}
