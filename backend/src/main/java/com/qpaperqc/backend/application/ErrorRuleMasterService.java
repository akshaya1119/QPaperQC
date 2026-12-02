package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ErrorRuleMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ErrorRuleMasterRepository;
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

/**
 * Catalog of QC error-checking rules (design spec §2.4). Follows the same mutable-row +
 * transaction_logs pattern every other master in this codebase uses. Simplified per direction to
 * just name + description — no rule_type/parameters/active for now.
 */
@Service
public class ErrorRuleMasterService {

    private final ErrorRuleMasterRepository repository;
    private final TransactionLogService transactionLogService;

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManager;

    public ErrorRuleMasterService(ErrorRuleMasterRepository repository, TransactionLogService transactionLogService) {
        this.repository = repository;
        this.transactionLogService = transactionLogService;
    }

    public List<ErrorRuleMaster> list() {
        return repository.findAllByOrderByDisplayOrderAsc();
    }

    public ErrorRuleMaster get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NoSuchElementException("Error rule not found: " + id));
    }

    @Transactional
    public ErrorRuleMaster create(String ruleName, String description, UUID severityId, Integer displayOrder, String actorUsername) {
        requireUniqueDisplayOrder(displayOrder, null);

        ErrorRuleMaster rule = new ErrorRuleMaster();
        rule.setRuleName(ruleName);
        rule.setDescription(description);
        rule.setSeverityId(severityId);
        rule.setDisplayOrder(displayOrder);
        rule.setUpdatedAt(OffsetDateTime.now());

        // created_at is DB-generated (not insertable), so saveAndFlush() + refresh() forces a
        // real re-read of the row rather than returning the in-memory entity with a null value.
        ErrorRuleMaster saved = repository.saveAndFlush(rule);
        entityManager.refresh(saved);

        transactionLogService.record("Error Rule", saved.getRuleId(), "ADD", null, snapshot(saved), actorUsername);
        return saved;
    }

    @Transactional
    public ErrorRuleMaster update(UUID id, String ruleName, String description, UUID severityId, Integer displayOrder, String actorUsername) {
        ErrorRuleMaster rule = get(id);
        requireUniqueDisplayOrder(displayOrder, id);
        Map<String, Object> before = snapshot(rule);

        rule.setRuleName(ruleName);
        rule.setDescription(description);
        rule.setSeverityId(severityId);
        rule.setDisplayOrder(displayOrder);
        rule.setUpdatedAt(OffsetDateTime.now());

        ErrorRuleMaster saved = repository.save(rule);

        transactionLogService.record("Error Rule", saved.getRuleId(), "EDIT", before, snapshot(saved), actorUsername);
        return saved;
    }

    private void requireUniqueDisplayOrder(Integer displayOrder, UUID excludingRuleId) {
        repository.findByDisplayOrder(displayOrder).ifPresent(existing -> {
            if (!existing.getRuleId().equals(excludingRuleId)) {
                throw new IllegalArgumentException(
                        "Ordering number " + displayOrder + " is already used by \"" + existing.getRuleName() + "\"");
            }
        });
    }

    private Map<String, Object> snapshot(ErrorRuleMaster rule) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("ruleName", rule.getRuleName());
        map.put("description", rule.getDescription());
        map.put("severityId", rule.getSeverityId());
        map.put("displayOrder", rule.getDisplayOrder());
        return map;
    }
}
