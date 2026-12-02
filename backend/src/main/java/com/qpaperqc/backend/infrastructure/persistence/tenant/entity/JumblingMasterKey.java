package com.qpaperqc.backend.infrastructure.persistence.tenant.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One "Upload" click of the master answer key CSV for a manuscript — append-only, same "latest
 * wins" pattern as {@link JumblingRun}: a re-upload creates a new key rather than overwriting the
 * previous one, so past uploads stay auditable.
 */
@Entity
@Table(name = "jumbling_master_keys")
public class JumblingMasterKey {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @Column(name = "transaction_id", nullable = false)
    private String transactionId;

    @Column(name = "uploaded_by", nullable = false)
    private String uploadedBy;

    @Column(name = "uploaded_at", insertable = false, updatable = false)
    private OffsetDateTime uploadedAt;

    @OneToMany(mappedBy = "masterKey", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<JumblingMasterKeyEntry> entries = new ArrayList<>();

    public UUID getId() {
        return id;
    }

    public String getTransactionId() {
        return transactionId;
    }

    public void setTransactionId(String transactionId) {
        this.transactionId = transactionId;
    }

    public String getUploadedBy() {
        return uploadedBy;
    }

    public void setUploadedBy(String uploadedBy) {
        this.uploadedBy = uploadedBy;
    }

    public OffsetDateTime getUploadedAt() {
        return uploadedAt;
    }

    public List<JumblingMasterKeyEntry> getEntries() {
        return entries;
    }

    public void addEntry(JumblingMasterKeyEntry entry) {
        entry.setMasterKey(this);
        entries.add(entry);
    }
}
