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
 * One "Import IDML" confirm for a manuscript — append-only, mirroring {@link MasterContentBatch}'s
 * pattern exactly: never updated or deleted, the latest one per transaction is what's read.
 * {@code storagePath} is the retained, human-corrected {@code .idml} file itself — later reused as
 * the donor for every jumbled variant, not just a source the data was extracted from.
 */
@Entity
@Table(name = "idml_import_batches")
public class IdmlImportBatch {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @Column(name = "transaction_id", nullable = false)
    private String transactionId;

    @Column(name = "actual_page_count", nullable = false)
    private int actualPageCount;

    @Column(name = "front_cover_page_count", nullable = false)
    private int frontCoverPageCount;

    @Column(name = "back_cover_page_count", nullable = false)
    private int backCoverPageCount;

    @Column(name = "storage_path", nullable = false)
    private String storagePath;

    @Column(name = "imported_by", nullable = false)
    private String importedBy;

    /** Each content page's filled height in points, comma-separated, page 1 first — null on older imports. */
    @Column(name = "content_page_heights")
    private String contentPageHeights;

    @Column(name = "imported_at", insertable = false, updatable = false)
    private OffsetDateTime importedAt;

    @OneToMany(mappedBy = "batch", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<IdmlImportQuestion> questions = new ArrayList<>();

    public UUID getId() {
        return id;
    }

    public String getTransactionId() {
        return transactionId;
    }

    public void setTransactionId(String transactionId) {
        this.transactionId = transactionId;
    }

    public int getActualPageCount() {
        return actualPageCount;
    }

    public void setActualPageCount(int actualPageCount) {
        this.actualPageCount = actualPageCount;
    }

    public int getFrontCoverPageCount() {
        return frontCoverPageCount;
    }

    public void setFrontCoverPageCount(int frontCoverPageCount) {
        this.frontCoverPageCount = frontCoverPageCount;
    }

    public int getBackCoverPageCount() {
        return backCoverPageCount;
    }

    public void setBackCoverPageCount(int backCoverPageCount) {
        this.backCoverPageCount = backCoverPageCount;
    }

    public String getStoragePath() {
        return storagePath;
    }

    public void setStoragePath(String storagePath) {
        this.storagePath = storagePath;
    }

    public String getImportedBy() {
        return importedBy;
    }

    public void setImportedBy(String importedBy) {
        this.importedBy = importedBy;
    }

    public OffsetDateTime getImportedAt() {
        return importedAt;
    }

    public List<IdmlImportQuestion> getQuestions() {
        return questions;
    }

    public void addQuestion(IdmlImportQuestion question) {
        question.setBatch(this);
        questions.add(question);
    }

    public String getContentPageHeights() {
        return contentPageHeights;
    }

    public void setContentPageHeights(String contentPageHeights) {
        this.contentPageHeights = contentPageHeights;
    }
}
