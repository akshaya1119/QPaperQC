package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExamTypeNameMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ExamTypeNameMasterRepository;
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

@Service
public class ExamTypeNameMasterService {

    private final ExamTypeNameMasterRepository repository;
    private final TransactionLogService transactionLogService;

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManager;

    public ExamTypeNameMasterService(ExamTypeNameMasterRepository repository, TransactionLogService transactionLogService) {
        this.repository = repository;
        this.transactionLogService = transactionLogService;
    }

    public List<ExamTypeNameMaster> list() {
        return repository.findAll();
    }

    public ExamTypeNameMaster get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NoSuchElementException("Exam type name not found: " + id));
    }

    @Transactional
    public ExamTypeNameMaster create(String name, String actorUsername) {
        requireUniqueName(name, null);

        ExamTypeNameMaster examTypeName = new ExamTypeNameMaster();
        examTypeName.setName(name);
        examTypeName.setUpdatedAt(OffsetDateTime.now());

        // created_at is DB-generated (not insertable), so saveAndFlush() + refresh() forces a
        // real re-read of the row rather than returning the in-memory entity with a null value.
        ExamTypeNameMaster saved = repository.saveAndFlush(examTypeName);
        entityManager.refresh(saved);

        transactionLogService.record("Exam Type Name", saved.getExamTypeNameId(), "ADD", null, snapshot(saved), actorUsername);
        return saved;
    }

    @Transactional
    public ExamTypeNameMaster update(UUID id, String name, String actorUsername) {
        ExamTypeNameMaster examTypeName = get(id);
        requireUniqueName(name, id);
        Map<String, Object> before = snapshot(examTypeName);

        examTypeName.setName(name);
        examTypeName.setUpdatedAt(OffsetDateTime.now());

        ExamTypeNameMaster saved = repository.save(examTypeName);

        transactionLogService.record("Exam Type Name", saved.getExamTypeNameId(), "EDIT", before, snapshot(saved), actorUsername);
        return saved;
    }

    private Map<String, Object> snapshot(ExamTypeNameMaster examTypeName) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", examTypeName.getName());
        return map;
    }

    private void requireUniqueName(String name, UUID excludingId) {
        repository.findByName(name)
                .filter(existing -> !existing.getExamTypeNameId().equals(excludingId))
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Exam type name already in use: " + name);
                });
    }
}
