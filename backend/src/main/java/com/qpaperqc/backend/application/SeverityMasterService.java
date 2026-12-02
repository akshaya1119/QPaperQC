package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.SeverityMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.SeverityMasterRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

/** Severity classification for Error Rule Master — every violation of a rule inherits its
 * severity from here. Same mutable-row + transaction_logs pattern as every other master. */
@Service
public class SeverityMasterService {

    private final SeverityMasterRepository repository;
    private final TransactionLogService transactionLogService;

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManager;

    public SeverityMasterService(SeverityMasterRepository repository, TransactionLogService transactionLogService) {
        this.repository = repository;
        this.transactionLogService = transactionLogService;
    }

    public List<SeverityMaster> list() {
        return repository.findAllOrderByRank();
    }

    public SeverityMaster get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NoSuchElementException("Severity not found: " + id));
    }

    @Transactional
    public SeverityMaster create(String severityName, int rank, String actorUsername) {
        SeverityMaster severity = new SeverityMaster();
        severity.setSeverityName(severityName);
        severity.setRank(rank);
        severity.setUpdatedAt(OffsetDateTime.now());

        SeverityMaster saved = repository.saveAndFlush(severity);
        entityManager.refresh(saved);

        transactionLogService.record("Severity", saved.getSeverityId(), "ADD", null, snapshot(saved), actorUsername);
        return saved;
    }

    @Transactional
    public SeverityMaster update(UUID id, String severityName, int rank, String actorUsername) {
        SeverityMaster severity = get(id);
        Map<String, Object> before = snapshot(severity);

        severity.setSeverityName(severityName);
        severity.setRank(rank);
        severity.setUpdatedAt(OffsetDateTime.now());
        SeverityMaster saved = repository.save(severity);

        transactionLogService.record("Severity", saved.getSeverityId(), "EDIT", before, snapshot(saved), actorUsername);
        return saved;
    }

    private Map<String, Object> snapshot(SeverityMaster severity) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("severityName", severity.getSeverityName());
        map.put("rank", severity.getRank());
        return map;
    }
}
