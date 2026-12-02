package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExamTypeMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ExamTypeMasterRepository;
import com.qpaperqc.backend.web.dto.CreateExamTypeRequest;
import com.qpaperqc.backend.web.dto.UpdateExamTypeRequest;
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
public class ExamTypeMasterService {

    private final ExamTypeMasterRepository repository;
    private final TransactionLogService transactionLogService;

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManager;

    public ExamTypeMasterService(ExamTypeMasterRepository repository, TransactionLogService transactionLogService) {
        this.repository = repository;
        this.transactionLogService = transactionLogService;
    }

    public List<ExamTypeMaster> list() {
        return repository.findAll();
    }

    public ExamTypeMaster get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NoSuchElementException("Exam type not found: " + id));
    }

    @Transactional
    public ExamTypeMaster create(CreateExamTypeRequest request, String actorUsername) {
        requireUniqueName(request.examTypeName(), null);

        ExamTypeMaster examType = new ExamTypeMaster();
        examType.setExamTypeName(request.examTypeName());
        examType.setDurationMinutes(request.durationMinutes());
        examType.setMarkingScheme(request.markingScheme());
        examType.setNegativeMarking(request.negativeMarking());
        examType.setUpdatedAt(OffsetDateTime.now());

        // created_at is DB-generated (not insertable) and the UUID id doesn't need a DB
        // round-trip to assign, so a plain save() doesn't flush the INSERT and a same-context
        // reload would hit the first-level cache instead of re-reading — saveAndFlush() +
        // refresh() forces a real re-read so the response reflects the DB-computed value.
        ExamTypeMaster saved = repository.saveAndFlush(examType);
        entityManager.refresh(saved);

        transactionLogService.record("Examination Type", saved.getExamTypeId(), "ADD", null, snapshot(saved), actorUsername);
        return saved;
    }

    @Transactional
    public ExamTypeMaster update(UUID id, UpdateExamTypeRequest request, String actorUsername) {
        ExamTypeMaster examType = get(id);
        requireUniqueName(request.examTypeName(), id);
        Map<String, Object> before = snapshot(examType);

        examType.setExamTypeName(request.examTypeName());
        examType.setDurationMinutes(request.durationMinutes());
        examType.setMarkingScheme(request.markingScheme());
        examType.setNegativeMarking(request.negativeMarking());
        examType.setUpdatedAt(OffsetDateTime.now());

        ExamTypeMaster saved = repository.save(examType);

        transactionLogService.record("Examination Type", saved.getExamTypeId(), "EDIT", before, snapshot(saved), actorUsername);
        return saved;
    }

    private Map<String, Object> snapshot(ExamTypeMaster examType) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("examTypeName", examType.getExamTypeName());
        map.put("durationMinutes", examType.getDurationMinutes());
        map.put("markingScheme", examType.getMarkingScheme());
        map.put("negativeMarking", examType.getNegativeMarking());
        return map;
    }

    private void requireUniqueName(String examTypeName, UUID excludingId) {
        repository.findByExamTypeName(examTypeName)
                .filter(existing -> !existing.getExamTypeId().equals(excludingId))
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Exam type name already in use: " + examTypeName);
                });
    }
}
