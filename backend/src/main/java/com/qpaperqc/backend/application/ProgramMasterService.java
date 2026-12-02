package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ProgramMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ExamTypeMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.GroupMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ProgramMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.SessionMasterRepository;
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
public class ProgramMasterService {

    private final ProgramMasterRepository repository;
    private final GroupMasterRepository groupMasterRepository;
    private final SessionMasterRepository sessionMasterRepository;
    private final ExamTypeMasterRepository examTypeMasterRepository;
    private final TransactionLogService transactionLogService;

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManager;

    public ProgramMasterService(ProgramMasterRepository repository, GroupMasterRepository groupMasterRepository,
                                 SessionMasterRepository sessionMasterRepository,
                                 ExamTypeMasterRepository examTypeMasterRepository,
                                 TransactionLogService transactionLogService) {
        this.repository = repository;
        this.groupMasterRepository = groupMasterRepository;
        this.sessionMasterRepository = sessionMasterRepository;
        this.examTypeMasterRepository = examTypeMasterRepository;
        this.transactionLogService = transactionLogService;
    }

    public List<ProgramMaster> list() {
        return repository.findAll();
    }

    public ProgramMaster get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NoSuchElementException("Program not found: " + id));
    }

    @Transactional
    public ProgramMaster create(String programCode, String programName, UUID groupId, UUID sessionId, UUID examTypeId,
                                 String actorUsername) {
        requireUniqueCode(programCode, null);
        requireReferencesExist(groupId, sessionId, examTypeId);

        ProgramMaster program = new ProgramMaster();
        program.setProgramCode(programCode);
        program.setProgramName(programName);
        program.setGroupId(groupId);
        program.setSessionId(sessionId);
        program.setExamTypeId(examTypeId);
        program.setUpdatedAt(OffsetDateTime.now());

        // created_at is DB-generated (not insertable), so saveAndFlush() + refresh() forces a
        // real re-read of the row rather than returning the in-memory entity with a null value.
        ProgramMaster saved = repository.saveAndFlush(program);
        entityManager.refresh(saved);

        transactionLogService.record("Program", saved.getProgramId(), "ADD", null, snapshot(saved), actorUsername);
        return saved;
    }

    @Transactional
    public ProgramMaster update(UUID id, String programCode, String programName, UUID groupId, UUID sessionId,
                                 UUID examTypeId, String actorUsername) {
        ProgramMaster program = get(id);
        requireUniqueCode(programCode, id);
        requireReferencesExist(groupId, sessionId, examTypeId);
        Map<String, Object> before = snapshot(program);

        program.setProgramCode(programCode);
        program.setProgramName(programName);
        program.setGroupId(groupId);
        program.setSessionId(sessionId);
        program.setExamTypeId(examTypeId);
        program.setUpdatedAt(OffsetDateTime.now());

        ProgramMaster saved = repository.save(program);

        transactionLogService.record("Program", saved.getProgramId(), "EDIT", before, snapshot(saved), actorUsername);
        return saved;
    }

    private void requireReferencesExist(UUID groupId, UUID sessionId, UUID examTypeId) {
        if (!groupMasterRepository.existsById(groupId)) {
            throw new IllegalArgumentException("Group not found: " + groupId);
        }
        if (!sessionMasterRepository.existsById(sessionId)) {
            throw new IllegalArgumentException("Session not found: " + sessionId);
        }
        if (!examTypeMasterRepository.existsById(examTypeId)) {
            throw new IllegalArgumentException("Exam type not found: " + examTypeId);
        }
    }

    private Map<String, Object> snapshot(ProgramMaster program) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("programCode", program.getProgramCode());
        map.put("programName", program.getProgramName());
        map.put("groupId", program.getGroupId().toString());
        map.put("sessionId", program.getSessionId().toString());
        map.put("examTypeId", program.getExamTypeId().toString());
        return map;
    }

    private void requireUniqueCode(String programCode, UUID excludingId) {
        repository.findByProgramCode(programCode)
                .filter(existing -> !existing.getProgramId().equals(excludingId))
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Program code already in use: " + programCode);
                });
    }
}
