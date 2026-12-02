package com.qpaperqc.backend.infrastructure.persistence.tenant.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
 * One "Start" click in the Jumbling Export popup — append-only, same pattern as {@link
 * JumblingRun}: a re-export creates a new batch rather than overwriting the previous one, so past
 * export attempts stay auditable. Always tied to the {@link JumblingRun} it exported (only allowed
 * once that run is accepted — see {@code JumblingExportAssemblyService}).
 */
@Entity
@Table(name = "jumbling_export_batches")
public class JumblingExportBatch {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @ManyToOne(fetch = jakarta.persistence.FetchType.LAZY)
    @JoinColumn(name = "run_id", nullable = false)
    private JumblingRun run;

    @Column(name = "destination_subfolder")
    private String destinationSubfolder;

    @Column(name = "exported_by", nullable = false)
    private String exportedBy;

    @Column(name = "exported_at", insertable = false, updatable = false)
    private OffsetDateTime exportedAt;

    @OneToMany(mappedBy = "batch", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<JumblingExportCopy> copies = new ArrayList<>();

    public UUID getId() {
        return id;
    }

    public JumblingRun getRun() {
        return run;
    }

    public void setRun(JumblingRun run) {
        this.run = run;
    }

    public String getDestinationSubfolder() {
        return destinationSubfolder;
    }

    public void setDestinationSubfolder(String destinationSubfolder) {
        this.destinationSubfolder = destinationSubfolder;
    }

    public String getExportedBy() {
        return exportedBy;
    }

    public void setExportedBy(String exportedBy) {
        this.exportedBy = exportedBy;
    }

    public OffsetDateTime getExportedAt() {
        return exportedAt;
    }

    public List<JumblingExportCopy> getCopies() {
        return copies;
    }

    public void addCopy(JumblingExportCopy copy) {
        copy.setBatch(this);
        copies.add(copy);
    }
}
