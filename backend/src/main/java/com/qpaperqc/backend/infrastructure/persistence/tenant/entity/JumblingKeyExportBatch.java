package com.qpaperqc.backend.infrastructure.persistence.tenant.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One "Generate" click in the Answer Keys popup — append-only, same pattern as {@link
 * JumblingExportBatch}: a re-generate creates a new batch rather than overwriting the previous one.
 * Always tied to the {@link JumblingRun} it was generated from (only allowed once that run is
 * accepted) and the exact {@link JumblingMasterKey} used, so a past batch's provenance is fully
 * reconstructable.
 */
@Entity
@Table(name = "jumbling_key_export_batches")
public class JumblingKeyExportBatch {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "run_id", nullable = false)
    private JumblingRun run;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "master_key_id", nullable = false)
    private JumblingMasterKey masterKey;

    @Column(name = "destination_subfolder")
    private String destinationSubfolder;

    @Column(name = "generated_by", nullable = false)
    private String generatedBy;

    @Column(name = "generated_at", insertable = false, updatable = false)
    private OffsetDateTime generatedAt;

    @OneToMany(mappedBy = "batch", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<JumblingKeyExportCopy> copies = new ArrayList<>();

    public UUID getId() {
        return id;
    }

    public JumblingRun getRun() {
        return run;
    }

    public void setRun(JumblingRun run) {
        this.run = run;
    }

    public JumblingMasterKey getMasterKey() {
        return masterKey;
    }

    public void setMasterKey(JumblingMasterKey masterKey) {
        this.masterKey = masterKey;
    }

    public String getDestinationSubfolder() {
        return destinationSubfolder;
    }

    public void setDestinationSubfolder(String destinationSubfolder) {
        this.destinationSubfolder = destinationSubfolder;
    }

    public String getGeneratedBy() {
        return generatedBy;
    }

    public void setGeneratedBy(String generatedBy) {
        this.generatedBy = generatedBy;
    }

    public OffsetDateTime getGeneratedAt() {
        return generatedAt;
    }

    public List<JumblingKeyExportCopy> getCopies() {
        return copies;
    }

    public void addCopy(JumblingKeyExportCopy copy) {
        copy.setBatch(this);
        copies.add(copy);
    }
}
