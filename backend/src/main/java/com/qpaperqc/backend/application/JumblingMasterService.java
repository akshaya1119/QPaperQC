package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.JumblingMasterRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/** Jumbling Master — the tenant's jumbling settings (one row). Changes are logged like every master. */
@Service
public class JumblingMasterService {

    private final JumblingMasterRepository repository;
    private final TransactionLogService transactionLogService;

    public JumblingMasterService(JumblingMasterRepository repository, TransactionLogService transactionLogService) {
        this.repository = repository;
        this.transactionLogService = transactionLogService;
    }

    /** The settings — created with the defaults if the row is somehow missing. */
    @Transactional
    public JumblingMaster get() {
        return repository.findFirstByOrderByCreatedAtAsc().orElseGet(() -> {
            JumblingMaster defaults = new JumblingMaster();
            defaults.setUpdatedAt(OffsetDateTime.now());
            return repository.saveAndFlush(defaults);
        });
    }

    @Transactional
    public JumblingMaster update(int lastPageFillPercent, String actorUsername) {
        if (lastPageFillPercent < 1 || lastPageFillPercent > 100) {
            throw new IllegalArgumentException("Last page fill % must be between 1 and 100");
        }
        JumblingMaster settings = get();
        Map<String, Object> before = snapshot(settings);
        settings.setLastPageFillPercent(lastPageFillPercent);
        settings.setUpdatedAt(OffsetDateTime.now());
        settings.setUpdatedBy(actorUsername);
        JumblingMaster saved = repository.save(settings);
        transactionLogService.record("JumblingMaster", saved.getJumblingMasterId(), "EDIT", before, snapshot(saved),
                actorUsername);
        return saved;
    }

    private static Map<String, Object> snapshot(JumblingMaster settings) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("lastPageFillPercent", settings.getLastPageFillPercent());
        return map;
    }
}
