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
@Table(name = "manuscript_qc_errors")
public class ManuscriptQcError {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "error_id")
    private UUID errorId;

    @Column(name = "run_id", nullable = false)
    private UUID runId;

    @Column(name = "transaction_id", nullable = false)
    private String transactionId;

    @Column(name = "rule_id", nullable = false)
    private UUID ruleId;

    @Column(name = "rule_name", nullable = false)
    private String ruleName;

    @Column(name = "question_number")
    private String questionNumber;

    /** The exact extracted-question row this error is about, when it's about one specific question
     * — question_number (text) isn't unique when the violation itself is a duplicate number. */
    @Column(name = "question_id")
    private UUID questionId;

    /** The other occurrence involved, for a duplicate-serial-number error. */
    @Column(name = "related_question_id")
    private UUID relatedQuestionId;

    @Column(name = "language")
    private String language;

    @Column(name = "category", nullable = false)
    private String category;

    @Column(name = "severity", nullable = false)
    private String severity;

    @Column(name = "detected_text")
    private String detectedText;

    @Column(name = "suggested_correction")
    private String suggestedCorrection;

    @Column(name = "description")
    private String description;

    @Column(name = "expected_value")
    private String expectedValue;

    @Column(name = "actual_value")
    private String actualValue;

    @Column(name = "status", nullable = false)
    private String status;

    @Column(name = "resolved_by")
    private String resolvedBy;

    @Column(name = "resolved_at")
    private OffsetDateTime resolvedAt;

    @Column(name = "created_at", insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    public UUID getErrorId() {
        return errorId;
    }

    public UUID getRunId() {
        return runId;
    }

    public void setRunId(UUID runId) {
        this.runId = runId;
    }

    public String getTransactionId() {
        return transactionId;
    }

    public void setTransactionId(String transactionId) {
        this.transactionId = transactionId;
    }

    public UUID getRuleId() {
        return ruleId;
    }

    public void setRuleId(UUID ruleId) {
        this.ruleId = ruleId;
    }

    public String getRuleName() {
        return ruleName;
    }

    public void setRuleName(String ruleName) {
        this.ruleName = fit(ruleName, 200);
    }

    public String getQuestionNumber() {
        return questionNumber;
    }

    public void setQuestionNumber(String questionNumber) {
        this.questionNumber = fit(questionNumber, 32);
    }

    public UUID getQuestionId() {
        return questionId;
    }

    public void setQuestionId(UUID questionId) {
        this.questionId = questionId;
    }

    public UUID getRelatedQuestionId() {
        return relatedQuestionId;
    }

    public void setRelatedQuestionId(UUID relatedQuestionId) {
        this.relatedQuestionId = relatedQuestionId;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = fit(language, 20);
    }

    public String getCategory() {
        return category;
    }

    public void setCategory(String category) {
        this.category = fit(category, 30);
    }

    public String getSeverity() {
        return severity;
    }

    public void setSeverity(String severity) {
        this.severity = fit(severity, 20);
    }

    public String getDetectedText() {
        return detectedText;
    }

    public void setDetectedText(String detectedText) {
        this.detectedText = detectedText;
    }

    public String getSuggestedCorrection() {
        return suggestedCorrection;
    }

    public void setSuggestedCorrection(String suggestedCorrection) {
        this.suggestedCorrection = suggestedCorrection;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getExpectedValue() {
        return expectedValue;
    }

    public void setExpectedValue(String expectedValue) {
        this.expectedValue = expectedValue;
    }

    public String getActualValue() {
        return actualValue;
    }

    public void setActualValue(String actualValue) {
        this.actualValue = actualValue;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = fit(status, 20);
    }

    public String getResolvedBy() {
        return resolvedBy;
    }

    public void setResolvedBy(String resolvedBy) {
        this.resolvedBy = fit(resolvedBy, 100);
    }

    public OffsetDateTime getResolvedAt() {
        return resolvedAt;
    }

    public void setResolvedAt(OffsetDateTime resolvedAt) {
        this.resolvedAt = resolvedAt;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    /** Values longer than their column are cut to fit, so one odd value can't fail saving a whole QC run. */
    private static String fit(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
