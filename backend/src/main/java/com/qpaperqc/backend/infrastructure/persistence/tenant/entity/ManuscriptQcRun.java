package com.qpaperqc.backend.infrastructure.persistence.tenant.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "manuscript_qc_runs")
public class ManuscriptQcRun {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "run_id")
    private UUID runId;

    @Column(name = "transaction_id", nullable = false)
    private String transactionId;

    @Column(name = "executed_by", nullable = false)
    private String executedBy;

    /** Nullable — a run started before this field existed, or without picking one, has none. Plain
     * UUID column, no @ManyToOne, same convention as every other master reference in this schema
     * (e.g. ManuscriptProcessingTransaction.subjectId) — resolved to a display name manually where
     * the run is rendered to a response. */
    @Column(name = "paper_config_id")
    private UUID paperConfigId;

    @Column(name = "executed_at", insertable = false, updatable = false)
    private OffsetDateTime executedAt;

    /** Null until every selected rule has finished — also null for runs recorded before V40, or
     * a run that failed part-way. */
    @Column(name = "completed_at")
    private OffsetDateTime completedAt;

    public UUID getRunId() {
        return runId;
    }

    public String getTransactionId() {
        return transactionId;
    }

    public void setTransactionId(String transactionId) {
        this.transactionId = transactionId;
    }

    public String getExecutedBy() {
        return executedBy;
    }

    public void setExecutedBy(String executedBy) {
        this.executedBy = executedBy;
    }

    public OffsetDateTime getExecutedAt() {
        return executedAt;
    }

    public UUID getPaperConfigId() {
        return paperConfigId;
    }

    public void setPaperConfigId(UUID paperConfigId) {
        this.paperConfigId = paperConfigId;
    }

    public OffsetDateTime getCompletedAt() {
        return completedAt;
    }

    public void setCompletedAt(OffsetDateTime completedAt) {
        this.completedAt = completedAt;
    }
}
