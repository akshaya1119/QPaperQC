package com.qpaperqc.backend.infrastructure.persistence.tenant.entity;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "extraction_records")
public class ExtractionRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @Column(name = "transaction_id", nullable = false)
    private String transactionId;

    @Column(name = "file_name", nullable = false)
    private String fileName;

    /** Display name, e.g. "English Only" / "Bilingual / mixed languages" — not the raw enum. */
    @Column(name = "language", nullable = false)
    private String language;

    @Column(name = "question_count", nullable = false)
    private int questionCount;

    @Column(name = "created_by")
    private String createdBy;

    /** Post-extraction consistency findings for a person to check, one per line — see V43. */
    @Column(name = "review_notes")
    private String reviewNotes;

    @Column(name = "created_at", insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    @OneToMany(mappedBy = "extractionRecord", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sequenceIndex ASC")
    private List<ExtractedQuestion> questions = new ArrayList<>();

    /** Passage / shared-figure groups (one row per group per language) — see V42. */
    @OneToMany(mappedBy = "extractionRecord", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("groupNumber ASC")
    private List<ExtractedQuestionGroup> groups = new ArrayList<>();

    public UUID getId() {
        return id;
    }

    public String getTransactionId() {
        return transactionId;
    }

    public void setTransactionId(String transactionId) {
        this.transactionId = transactionId;
    }

    public String getFileName() {
        return fileName;
    }

    public void setFileName(String fileName) {
        this.fileName = fileName;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public int getQuestionCount() {
        return questionCount;
    }

    public void setQuestionCount(int questionCount) {
        this.questionCount = questionCount;
    }

    public String getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(String createdBy) {
        this.createdBy = createdBy;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public List<ExtractedQuestion> getQuestions() {
        return questions;
    }

    public void addQuestion(ExtractedQuestion question) {
        question.setExtractionRecord(this);
        questions.add(question);
    }

    public List<ExtractedQuestionGroup> getGroups() {
        return groups;
    }

    public void addGroup(ExtractedQuestionGroup group) {
        group.setExtractionRecord(this);
        groups.add(group);
    }

    public String getReviewNotes() {
        return reviewNotes;
    }

    public void setReviewNotes(String reviewNotes) {
        this.reviewNotes = reviewNotes;
    }
}
