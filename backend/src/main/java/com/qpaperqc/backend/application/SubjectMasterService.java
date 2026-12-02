package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.SubjectMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.SubjectMasterRepository;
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

/** Subject catalog backing the Receiving Manuscript dropdown. Same mutable-row +
 * transaction_logs pattern as every other master. */
@Service
public class SubjectMasterService {

    private final SubjectMasterRepository repository;
    private final TransactionLogService transactionLogService;

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManager;

    public SubjectMasterService(SubjectMasterRepository repository, TransactionLogService transactionLogService) {
        this.repository = repository;
        this.transactionLogService = transactionLogService;
    }

    public List<SubjectMaster> list() {
        return repository.findAllOrderByName();
    }

    public SubjectMaster get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NoSuchElementException("Subject not found: " + id));
    }

    @Transactional
    public SubjectMaster create(String subjectName, String actorUsername) {
        SubjectMaster subject = new SubjectMaster();
        subject.setSubjectName(subjectName);
        subject.setUpdatedAt(OffsetDateTime.now());

        SubjectMaster saved = repository.saveAndFlush(subject);
        entityManager.refresh(saved);

        transactionLogService.record("Subject", saved.getSubjectId(), "ADD", null, snapshot(saved), actorUsername);
        return saved;
    }

    @Transactional
    public SubjectMaster update(UUID id, String subjectName, String actorUsername) {
        SubjectMaster subject = get(id);
        Map<String, Object> before = snapshot(subject);

        subject.setSubjectName(subjectName);
        subject.setUpdatedAt(OffsetDateTime.now());
        SubjectMaster saved = repository.save(subject);

        transactionLogService.record("Subject", saved.getSubjectId(), "EDIT", before, snapshot(saved), actorUsername);
        return saved;
    }

    private Map<String, Object> snapshot(SubjectMaster subject) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("subjectName", subject.getSubjectName());
        return map;
    }
}
