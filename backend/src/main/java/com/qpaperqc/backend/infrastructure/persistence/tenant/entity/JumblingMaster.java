package com.qpaperqc.backend.infrastructure.persistence.tenant.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/** Jumbling Master — the tenant's jumbling settings; a single row (see V47). */
@Entity
@Table(name = "jumbling_masters")
public class JumblingMaster {

    public static final int DEFAULT_LAST_PAGE_FILL_PERCENT = 90;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "jumbling_master_id")
    private UUID jumblingMasterId;

    /** The last content page may be in a page-jumbling rule only when its content is at least this %
     * as tall as the least-filled other content page. */
    @Column(name = "last_page_fill_percent", nullable = false)
    private int lastPageFillPercent = DEFAULT_LAST_PAGE_FILL_PERCENT;

    @Column(name = "created_at", insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @Column(name = "updated_by")
    private String updatedBy;

    public UUID getJumblingMasterId() {
        return jumblingMasterId;
    }

    public int getLastPageFillPercent() {
        return lastPageFillPercent;
    }

    public void setLastPageFillPercent(int lastPageFillPercent) {
        this.lastPageFillPercent = lastPageFillPercent;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public String getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(String updatedBy) {
        this.updatedBy = updatedBy;
    }
}
