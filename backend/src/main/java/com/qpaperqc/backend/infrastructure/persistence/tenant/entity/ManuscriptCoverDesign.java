package com.qpaperqc.backend.infrastructure.persistence.tenant.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Per-manuscript front and back booklet cover page design (optional snapshot/override derived from
 * a reusable {@link CoverPageTemplate}).
 */
@Entity
@Table(name = "manuscript_cover_designs")
public class ManuscriptCoverDesign {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @Column(name = "transaction_id", nullable = false, unique = true, length = 120)
    private String transactionId;

    @Column(name = "template_id")
    private UUID templateId;

    @Column(name = "include_front_cover", nullable = false)
    private boolean includeFrontCover = true;

    @Column(name = "include_back_cover", nullable = false)
    private boolean includeBackCover = true;

    @Column(name = "front_cover_page_count")
    private Integer frontCoverPageCount;

    @Column(name = "back_cover_page_count")
    private Integer backCoverPageCount;

    @Column(name = "design_json", nullable = false, columnDefinition = "TEXT")
    private String designJson;

    @Column(name = "updated_by", length = 150)
    private String updatedBy;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt = OffsetDateTime.now();

    public UUID getId() {
        return id;
    }

    public String getTransactionId() {
        return transactionId;
    }

    public void setTransactionId(String transactionId) {
        this.transactionId = transactionId;
    }

    public UUID getTemplateId() {
        return templateId;
    }

    public void setTemplateId(UUID templateId) {
        this.templateId = templateId;
    }

    public boolean isIncludeFrontCover() {
        return includeFrontCover;
    }

    public void setIncludeFrontCover(boolean includeFrontCover) {
        this.includeFrontCover = includeFrontCover;
    }

    public boolean isIncludeBackCover() {
        return includeBackCover;
    }

    public void setIncludeBackCover(boolean includeBackCover) {
        this.includeBackCover = includeBackCover;
    }

    public Integer getFrontCoverPageCount() {
        return frontCoverPageCount;
    }

    public void setFrontCoverPageCount(Integer frontCoverPageCount) {
        this.frontCoverPageCount = frontCoverPageCount;
    }

    public Integer getBackCoverPageCount() {
        return backCoverPageCount;
    }

    public void setBackCoverPageCount(Integer backCoverPageCount) {
        this.backCoverPageCount = backCoverPageCount;
    }

    public String getDesignJson() {
        return designJson;
    }

    public void setDesignJson(String designJson) {
        this.designJson = designJson;
    }

    public String getUpdatedBy() {
        return updatedBy;
    }

    public void setUpdatedBy(String updatedBy) {
        this.updatedBy = updatedBy;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
