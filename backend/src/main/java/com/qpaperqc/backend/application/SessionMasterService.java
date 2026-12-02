package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.SessionMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.SessionMasterRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class SessionMasterService {

    private final SessionMasterRepository repository;
    private final TransactionLogService transactionLogService;

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManager;

    public SessionMasterService(SessionMasterRepository repository, TransactionLogService transactionLogService) {
        this.repository = repository;
        this.transactionLogService = transactionLogService;
    }

    public List<SessionMaster> list() {
        return repository.findAll();
    }

    public SessionMaster get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NoSuchElementException("Session not found: " + id));
    }

    @Transactional
    public SessionMaster create(String sessionName, LocalDate startDate, LocalDate endDate, String actorUsername) {
        requireValidRange(startDate, endDate);

        SessionMaster session = new SessionMaster();
        session.setSessionName(sessionName);
        session.setStartDate(startDate);
        session.setEndDate(endDate);
        session.setUpdatedAt(OffsetDateTime.now());

        // created_at is DB-generated (not insertable), so saveAndFlush() + refresh() forces a
        // real re-read of the row rather than returning the in-memory entity with a null value.
        SessionMaster saved = repository.saveAndFlush(session);
        entityManager.refresh(saved);

        transactionLogService.record("Session", saved.getSessionId(), "ADD", null, snapshot(saved), actorUsername);
        return saved;
    }

    public SessionMaster update(UUID id, String sessionName, LocalDate startDate, LocalDate endDate, String actorUsername) {
        SessionMaster session = get(id);
        requireValidRange(startDate, endDate);
        Map<String, Object> before = snapshot(session);

        session.setSessionName(sessionName);
        session.setStartDate(startDate);
        session.setEndDate(endDate);
        session.setUpdatedAt(OffsetDateTime.now());

        SessionMaster saved = repository.save(session);

        transactionLogService.record("Session", saved.getSessionId(), "EDIT", before, snapshot(saved), actorUsername);
        return saved;
    }

    private void requireValidRange(LocalDate startDate, LocalDate endDate) {
        if (endDate.isBefore(startDate)) {
            throw new IllegalArgumentException("End date cannot be before start date");
        }
    }

    private Map<String, Object> snapshot(SessionMaster session) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("sessionName", session.getSessionName());
        map.put("startDate", session.getStartDate().toString());
        map.put("endDate", session.getEndDate().toString());
        return map;
    }
}
