package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.GroupMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.GroupMasterRepository;
import com.qpaperqc.backend.infrastructure.storage.FileStorageService;
import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;

@Service
public class GroupMasterService {

    private static final Set<String> ALLOWED_LOGO_TYPES =
            Set.of("image/png", "image/jpeg", "image/gif", "image/webp");

    private final GroupMasterRepository repository;
    private final FileStorageService fileStorageService;
    private final TransactionLogService transactionLogService;

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManager;

    public GroupMasterService(GroupMasterRepository repository, FileStorageService fileStorageService,
                               TransactionLogService transactionLogService) {
        this.repository = repository;
        this.fileStorageService = fileStorageService;
        this.transactionLogService = transactionLogService;
    }

    public List<GroupMaster> list() {
        return repository.findAll();
    }

    public GroupMaster get(UUID id) {
        return repository.findById(id).orElseThrow(() -> new NoSuchElementException("Group not found: " + id));
    }

    @Transactional
    public GroupMaster create(String groupName, String groupCode, String contact, String address, MultipartFile logo,
                               String actorUsername) {
        requireUniqueCode(groupCode, null);

        GroupMaster group = new GroupMaster();
        group.setGroupName(groupName);
        group.setGroupCode(groupCode);
        group.setContact(contact);
        group.setAddress(address);
        applyLogo(group, logo);
        group.setUpdatedAt(OffsetDateTime.now());

        // created_at is DB-generated (not insertable) and the UUID id doesn't need a DB
        // round-trip to assign, so a plain save() doesn't flush the INSERT and a same-context
        // reload would hit the first-level cache instead of re-reading — saveAndFlush() +
        // refresh() forces a real re-read so the response reflects the DB-computed value.
        GroupMaster saved = repository.saveAndFlush(group);
        entityManager.refresh(saved);

        transactionLogService.record("Group", saved.getGroupId(), "ADD", null, snapshot(saved), actorUsername);
        return saved;
    }

    public GroupMaster update(UUID id, String groupName, String groupCode, String contact, String address, MultipartFile logo,
                               String actorUsername) {
        GroupMaster group = get(id);
        requireUniqueCode(groupCode, id);
        Map<String, Object> before = snapshot(group);

        group.setGroupName(groupName);
        group.setGroupCode(groupCode);
        group.setContact(contact);
        group.setAddress(address);

        if (logo != null && !logo.isEmpty()) {
            if (group.getLogoPath() != null) {
                fileStorageService.delete(group.getLogoPath());
            }
            applyLogo(group, logo);
        }

        group.setUpdatedAt(OffsetDateTime.now());
        GroupMaster saved = repository.save(group);

        transactionLogService.record("Group", saved.getGroupId(), "EDIT", before, snapshot(saved), actorUsername);
        return saved;
    }

    private Map<String, Object> snapshot(GroupMaster group) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("groupName", group.getGroupName());
        map.put("groupCode", group.getGroupCode());
        map.put("contact", group.getContact());
        map.put("address", group.getAddress());
        return map;
    }

    public byte[] readLogo(GroupMaster group) {
        return fileStorageService.read(group.getLogoPath());
    }

    private void requireUniqueCode(String groupCode, UUID excludingId) {
        repository.findByGroupCode(groupCode)
                .filter(existing -> !existing.getGroupId().equals(excludingId))
                .ifPresent(existing -> {
                    throw new IllegalArgumentException("Group code already in use: " + groupCode);
                });
    }

    private static final long MAX_LOGO_BYTES = 5L * 1024 * 1024;

    private void applyLogo(GroupMaster group, MultipartFile logo) {
        if (logo == null || logo.isEmpty()) {
            return;
        }
        if (!ALLOWED_LOGO_TYPES.contains(logo.getContentType())) {
            throw new IllegalArgumentException("Unsupported logo file type: " + logo.getContentType());
        }
        // Previously enforced for free by the global 5MB multipart ceiling — now explicit here
        // since that ceiling was raised (to 25MB) for manuscript uploads elsewhere in the app.
        if (logo.getSize() > MAX_LOGO_BYTES) {
            throw new IllegalArgumentException("Logo file is too large (max 5MB)");
        }

        FileStorageService.StoredFile stored = fileStorageService.store(logo, "group-logos/" + TenantContext.get());
        group.setLogoPath(stored.relativePath());
        group.setLogoContentType(stored.contentType());
    }
}
