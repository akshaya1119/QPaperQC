package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PaperConfigMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.PaperConfigMasterRepository;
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
public class PaperConfigMasterService {

    private final PaperConfigMasterRepository repository;
    private final TransactionLogService transactionLogService;

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManager;

    public PaperConfigMasterService(PaperConfigMasterRepository repository, TransactionLogService transactionLogService) {
        this.repository = repository;
        this.transactionLogService = transactionLogService;
    }

    public List<PaperConfigMaster> list() {
        return repository.findAll();
    }

    public PaperConfigMaster get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NoSuchElementException("Paper config not found: " + id));
    }

    @Transactional
    public PaperConfigMaster create(String code, String configName, Integer numberOfQuestions, Integer numberOfOptions,
                                     String paperType, String field1, String field2, String actorUsername) {
        requireUniqueCode(code, null);
        requireValidPaperType(paperType);

        PaperConfigMaster config = new PaperConfigMaster();
        config.setCode(code);
        config.setConfigName(configName);
        config.setNumberOfQuestions(numberOfQuestions);
        config.setNumberOfOptions(numberOfOptions);
        config.setPaperType(paperType);
        config.setField1(field1);
        config.setField2(field2);
        config.setUpdatedAt(OffsetDateTime.now());

        // created_at is DB-generated (not insertable), so saveAndFlush() + refresh() forces a
        // real re-read of the row rather than returning the in-memory entity with a null value.
        PaperConfigMaster saved = repository.saveAndFlush(config);
        entityManager.refresh(saved);

        transactionLogService.record("PaperConfig", saved.getPaperConfigId(), "ADD", null, snapshot(saved), actorUsername);
        return saved;
    }

    @Transactional
    public PaperConfigMaster update(UUID id, String code, String configName, Integer numberOfQuestions,
                                     Integer numberOfOptions, String paperType, String field1, String field2,
                                     String actorUsername) {
        PaperConfigMaster config = get(id);
        requireUniqueCode(code, id);
        requireValidPaperType(paperType);
        Map<String, Object> before = snapshot(config);

        config.setCode(code);
        config.setConfigName(configName);
        config.setNumberOfQuestions(numberOfQuestions);
        config.setNumberOfOptions(numberOfOptions);
        config.setPaperType(paperType);
        config.setField1(field1);
        config.setField2(field2);
        config.setUpdatedAt(OffsetDateTime.now());

        PaperConfigMaster saved = repository.save(config);

        transactionLogService.record("PaperConfig", saved.getPaperConfigId(), "EDIT", before, snapshot(saved), actorUsername);
        return saved;
    }

    private void requireUniqueCode(String code, UUID excludingId) {
        repository.findByCode(code)
                .filter(existing -> !existing.getPaperConfigId().equals(excludingId))
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Code already in use: " + code);
                });
    }

    private void requireValidPaperType(String paperType) {
        try {
            PaperType.valueOf(paperType);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unsupported paper type: " + paperType);
        }
    }

    private Map<String, Object> snapshot(PaperConfigMaster config) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("code", config.getCode());
        map.put("configName", config.getConfigName());
        map.put("numberOfQuestions", config.getNumberOfQuestions());
        map.put("numberOfOptions", config.getNumberOfOptions());
        map.put("paperType", config.getPaperType());
        map.put("field1", config.getField1());
        map.put("field2", config.getField2());
        return map;
    }
}
