package com.qpaperqc.backend.infrastructure.persistence.tenant.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/** A question's own font size / spacing in the IDML export (null = as the paper). Kept per manuscript. */
@Entity
@Table(name = "idml_question_formats")
public class IdmlQuestionFormat {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @Column(name = "transaction_id", nullable = false)
    private String transactionId;

    @Column(name = "question_number", nullable = false)
    private String questionNumber;

    @Column(name = "font_size")
    private Double fontSize;

    @Column(name = "space_after_question")
    private Double spaceAfterQuestion;

    @Column(name = "space_after_options")
    private Double spaceAfterOptions;

    /** Bilingual: this question's Hindi column font size (null = as the paper). */
    @Column(name = "other_font_size")
    private Double otherFontSize;

    public Double getOtherFontSize() {
        return otherFontSize;
    }

    public void setOtherFontSize(Double otherFontSize) {
        this.otherFontSize = otherFontSize;
    }

    @Column(name = "updated_by")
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

    public String getQuestionNumber() {
        return questionNumber;
    }

    public void setQuestionNumber(String questionNumber) {
        this.questionNumber = questionNumber;
    }

    public Double getFontSize() {
        return fontSize;
    }

    public void setFontSize(Double fontSize) {
        this.fontSize = fontSize;
    }

    public Double getSpaceAfterQuestion() {
        return spaceAfterQuestion;
    }

    public void setSpaceAfterQuestion(Double spaceAfterQuestion) {
        this.spaceAfterQuestion = spaceAfterQuestion;
    }

    public Double getSpaceAfterOptions() {
        return spaceAfterOptions;
    }

    public void setSpaceAfterOptions(Double spaceAfterOptions) {
        this.spaceAfterOptions = spaceAfterOptions;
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
