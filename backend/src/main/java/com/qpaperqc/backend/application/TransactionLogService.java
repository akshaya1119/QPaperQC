package com.qpaperqc.backend.application;

import tools.jackson.databind.ObjectMapper;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.TransactionLog;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.TransactionLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class TransactionLogService {

    private final TransactionLogRepository repository;
    private final ObjectMapper objectMapper;

    public TransactionLogService(TransactionLogRepository repository, ObjectMapper objectMapper) {
        this.repository = repository;
        this.objectMapper = objectMapper;
    }

    /**
     * {@code recordId} is {@link Object}, not {@link String}, so every existing call site passing
     * a master entity's UUID id keeps compiling unchanged — it's just rendered via toString().
     */
    @Transactional
    public void record(String entityType, Object recordId, String changeType,
                        Map<String, Object> before, Map<String, Object> after, String changedByUsername) {
        TransactionLog log = new TransactionLog();
        log.setEntityType(entityType);
        log.setRecordId(recordId != null ? recordId.toString() : null);
        log.setChangeType(changeType);
        log.setBeforeData(before != null ? toJson(before) : null);
        log.setAfterData(after != null ? toJson(after) : null);
        log.setChangedByUsername(changedByUsername);
        repository.save(log);
    }

    public List<TransactionLog> search(OffsetDateTime fromDate, OffsetDateTime toDate, String username,
                                        String entityType, String recordId, String beforeText, String afterText) {
        return repository.search(
                fromDate, toDate,
                blankToNull(username), blankToNull(entityType), recordId,
                blankToNull(beforeText), blankToNull(afterText));
    }

    /** One page of the log (0-based page index), newest first. */
    public Page<TransactionLog> searchPage(OffsetDateTime fromDate, OffsetDateTime toDate, String username,
                                           String entityType, String recordId, String beforeText, String afterText,
                                           int page, int size) {
        return repository.searchPage(
                fromDate, toDate,
                blankToNull(username), blankToNull(entityType), recordId,
                blankToNull(beforeText), blankToNull(afterText),
                PageRequest.of(Math.max(0, page), Math.min(Math.max(1, size), 200)));
    }

    private String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value;
    }

    private String toJson(Map<String, Object> data) {
        try {
            return objectMapper.writeValueAsString(data);
        } catch (Exception e) {
            return "{}";
        }
    }
}
