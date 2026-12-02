package com.qpaperqc.backend.application;

import com.qpaperqc.backend.application.extraction.PaperLanguage;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PinnedOptionMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.PinnedOptionMasterRepository;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class PinnedOptionMasterService {

    /** Every single-language Paper Language option (Receiving Manuscript), excluding BILINGUAL —
     * the same source of truth, so a new single language added there is automatically allowed
     * here too, per the user's explicit requirement. */
    private static final Set<String> ALLOWED_LANGUAGES = Arrays.stream(PaperLanguage.values())
            .filter(language -> language != PaperLanguage.BILINGUAL)
            .map(Enum::name)
            .collect(Collectors.toSet());

    private final PinnedOptionMasterRepository repository;
    private final TransactionLogService transactionLogService;

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManager;

    public PinnedOptionMasterService(PinnedOptionMasterRepository repository, TransactionLogService transactionLogService) {
        this.repository = repository;
        this.transactionLogService = transactionLogService;
    }

    public List<PinnedOptionMaster> list() {
        return repository.findAll();
    }

    public PinnedOptionMaster get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NoSuchElementException("Pinned option not found: " + id));
    }

    @Transactional
    public PinnedOptionMaster create(String optionText, String position, String language, String actorUsername) {
        requireValid(position, language);

        PinnedOptionMaster pinnedOption = new PinnedOptionMaster();
        pinnedOption.setOptionText(optionText.trim());
        pinnedOption.setPosition(position);
        pinnedOption.setLanguage(language);
        pinnedOption.setUpdatedAt(OffsetDateTime.now());

        // created_at is DB-generated (not insertable), so saveAndFlush() + refresh() forces a
        // real re-read of the row rather than returning the in-memory entity with a null value.
        PinnedOptionMaster saved = repository.saveAndFlush(pinnedOption);
        entityManager.refresh(saved);

        transactionLogService.record("PinnedOption", saved.getPinnedOptionId(), "ADD", null, snapshot(saved), actorUsername);
        return saved;
    }

    public PinnedOptionMaster update(UUID id, String optionText, String position, String language, String actorUsername) {
        PinnedOptionMaster pinnedOption = get(id);
        requireValid(position, language);
        Map<String, Object> before = snapshot(pinnedOption);

        pinnedOption.setOptionText(optionText.trim());
        pinnedOption.setPosition(position);
        pinnedOption.setLanguage(language);
        pinnedOption.setUpdatedAt(OffsetDateTime.now());

        PinnedOptionMaster saved = repository.save(pinnedOption);

        transactionLogService.record("PinnedOption", saved.getPinnedOptionId(), "EDIT", before, snapshot(saved), actorUsername);
        return saved;
    }

    private void requireValid(String position, String language) {
        try {
            PinnedOptionPosition.valueOf(position);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Unsupported position: " + position);
        }
        if (!ALLOWED_LANGUAGES.contains(language)) {
            throw new IllegalArgumentException("Unsupported language: " + language);
        }
    }

    private Map<String, Object> snapshot(PinnedOptionMaster pinnedOption) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("optionText", pinnedOption.getOptionText());
        map.put("position", pinnedOption.getPosition());
        map.put("language", pinnedOption.getLanguage());
        return map;
    }
}
