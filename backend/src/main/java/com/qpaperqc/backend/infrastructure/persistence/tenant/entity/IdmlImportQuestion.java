package com.qpaperqc.backend.infrastructure.persistence.tenant.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.UUID;

/**
 * One question's real, rendered facts recovered from a human-corrected IDML re-import: its actual
 * height (summed across whichever rows/frame belong to it — see {@code IdmlPackageReader}), and
 * whether a real image now sits in what was an empty placeholder. One row per {@code
 * questionNumber}, not per language — a Bilingual question's row height is shared across its
 * English/Hindi columns since they're the same IDML Table row.
 */
@Entity
@Table(name = "idml_import_questions")
public class IdmlImportQuestion {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "batch_id", nullable = false)
    private IdmlImportBatch batch;

    @Column(name = "question_number", nullable = false)
    private String questionNumber;

    @Column(name = "rendered_height_points", nullable = false)
    private double renderedHeightPoints;

    @Column(name = "has_real_image", nullable = false)
    private boolean hasRealImage;

    @Column(name = "image_path")
    private String imagePath;

    /** Content page the question is on in the imported file (1 = first page after the front covers),
     * and its place on that page — null on imports made before pages were recorded. */
    @Column(name = "page_number")
    private Integer pageNumber;

    @Column(name = "position_on_page")
    private Integer positionOnPage;

    public UUID getId() {
        return id;
    }

    public IdmlImportBatch getBatch() {
        return batch;
    }

    public void setBatch(IdmlImportBatch batch) {
        this.batch = batch;
    }

    public String getQuestionNumber() {
        return questionNumber;
    }

    public void setQuestionNumber(String questionNumber) {
        this.questionNumber = questionNumber;
    }

    public double getRenderedHeightPoints() {
        return renderedHeightPoints;
    }

    public void setRenderedHeightPoints(double renderedHeightPoints) {
        this.renderedHeightPoints = renderedHeightPoints;
    }

    public boolean isHasRealImage() {
        return hasRealImage;
    }

    public void setHasRealImage(boolean hasRealImage) {
        this.hasRealImage = hasRealImage;
    }

    public String getImagePath() {
        return imagePath;
    }

    public void setImagePath(String imagePath) {
        this.imagePath = imagePath;
    }

    public Integer getPageNumber() {
        return pageNumber;
    }

    public void setPageNumber(Integer pageNumber) {
        this.pageNumber = pageNumber;
    }

    public Integer getPositionOnPage() {
        return positionOnPage;
    }

    public void setPositionOnPage(Integer positionOnPage) {
        this.positionOnPage = positionOnPage;
    }
}
