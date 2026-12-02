package com.qpaperqc.backend.infrastructure.persistence.tenant.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "manuscript_processing_transactions")
public class ManuscriptProcessingTransaction {

    @Id
    @Column(name = "transaction_id")
    private String transactionId;

    @Column(name = "program_id", nullable = false)
    private UUID programId;

    @Column(name = "subject_id", nullable = false)
    private UUID subjectId;

    @Column(name = "code", nullable = false)
    private String code;

    @Column(name = "processing_date", nullable = false)
    private LocalDate processingDate;

    @Column(name = "language", nullable = false)
    private String language;

    @Column(name = "image_capture_enabled", nullable = false)
    private boolean imageCaptureEnabled;

    /** A school-style paper split into sections (प्र.१ अ) / ब) …), each with its own instruction and
     * its own numbering — extraction captures the sections; see V45. */
    @Column(name = "sectioned_paper", nullable = false)
    private boolean sectionedPaper;

    @Column(name = "field1")
    private String field1;

    @Column(name = "field2")
    private String field2;

    @Column(name = "field3")
    private String field3;

    @Column(name = "field4")
    private String field4;

    @Column(name = "field5")
    private String field5;

    @Column(name = "file_path", nullable = false)
    private String filePath;

    @Column(name = "file_content_type", nullable = false)
    private String fileContentType;

    @Column(name = "original_file_name", nullable = false)
    private String originalFileName;

    @Column(name = "status", nullable = false)
    private String status;

    @Column(name = "failure_reason")
    private String failureReason;

    @Column(name = "total_chunks")
    private Integer totalChunks;

    @Column(name = "completed_chunks", nullable = false)
    private int completedChunks;

    @Column(name = "total_pages")
    private Integer totalPages;

    @Column(name = "pages_processed", nullable = false)
    private int pagesProcessed;

    @Column(name = "questions_found", nullable = false)
    private int questionsFound;

    @Column(name = "uploaded_by", nullable = false)
    private String uploadedBy;

    @Column(name = "priority", nullable = false)
    private int priority = 100;

    @Column(name = "prioritized_by")
    private String prioritizedBy;

    @Column(name = "prioritized_at")
    private OffsetDateTime prioritizedAt;

    @Column(name = "processing_started_by")
    private String processingStartedBy;

    @Column(name = "processing_started_at")
    private OffsetDateTime processingStartedAt;

    /** Preview Manuscript (see V46) — Digital Typing needs this before it will claim the file. */
    @Column(name = "preview_confirmed", nullable = false)
    private boolean previewConfirmed;

    @Column(name = "preview_confirmed_by")
    private String previewConfirmedBy;

    @Column(name = "preview_confirmed_at")
    private OffsetDateTime previewConfirmedAt;

    /** The file as uploaded, kept once a preview has turned pages; {@link #filePath} is then the turned copy. */
    @Column(name = "original_file_path")
    private String originalFilePath;

    /** JSON array of the AI's suggested clockwise turn per page (null entries where it couldn't tell). */
    @Column(name = "orientation_suggestions")
    private String orientationSuggestions;

    @Column(name = "orientation_checked_at")
    private OffsetDateTime orientationCheckedAt;

    /** When Paper QC last added or renumbered a question (V48) — Question QC needs an error check after it. */
    @Column(name = "paper_qc_changed_at")
    private OffsetDateTime paperQcChangedAt;

    /** The first Question QC change (V50) — Paper QC is read-only from then on, unless an Administrator unlocks it. */
    @Column(name = "question_qc_started_at")
    private OffsetDateTime questionQcStartedAt;

    @Column(name = "created_at", insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public String getTransactionId() {
        return transactionId;
    }

    public void setTransactionId(String transactionId) {
        this.transactionId = transactionId;
    }

    public UUID getProgramId() {
        return programId;
    }

    public void setProgramId(UUID programId) {
        this.programId = programId;
    }

    public UUID getSubjectId() {
        return subjectId;
    }

    public void setSubjectId(UUID subjectId) {
        this.subjectId = subjectId;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public LocalDate getProcessingDate() {
        return processingDate;
    }

    public void setProcessingDate(LocalDate processingDate) {
        this.processingDate = processingDate;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public boolean isImageCaptureEnabled() {
        return imageCaptureEnabled;
    }

    public boolean isSectionedPaper() {
        return sectionedPaper;
    }

    public void setSectionedPaper(boolean sectionedPaper) {
        this.sectionedPaper = sectionedPaper;
    }

    public void setImageCaptureEnabled(boolean imageCaptureEnabled) {
        this.imageCaptureEnabled = imageCaptureEnabled;
    }

    public String getField1() {
        return field1;
    }

    public void setField1(String field1) {
        this.field1 = field1;
    }

    public String getField2() {
        return field2;
    }

    public void setField2(String field2) {
        this.field2 = field2;
    }

    public String getField3() {
        return field3;
    }

    public void setField3(String field3) {
        this.field3 = field3;
    }

    public String getField4() {
        return field4;
    }

    public void setField4(String field4) {
        this.field4 = field4;
    }

    public String getField5() {
        return field5;
    }

    public void setField5(String field5) {
        this.field5 = field5;
    }

    public String getFilePath() {
        return filePath;
    }

    public void setFilePath(String filePath) {
        this.filePath = filePath;
    }

    public String getFileContentType() {
        return fileContentType;
    }

    public void setFileContentType(String fileContentType) {
        this.fileContentType = fileContentType;
    }

    public String getOriginalFileName() {
        return originalFileName;
    }

    public void setOriginalFileName(String originalFileName) {
        this.originalFileName = originalFileName;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }

    public Integer getTotalChunks() {
        return totalChunks;
    }

    public void setTotalChunks(Integer totalChunks) {
        this.totalChunks = totalChunks;
    }

    public int getCompletedChunks() {
        return completedChunks;
    }

    public void setCompletedChunks(int completedChunks) {
        this.completedChunks = completedChunks;
    }

    public Integer getTotalPages() {
        return totalPages;
    }

    public void setTotalPages(Integer totalPages) {
        this.totalPages = totalPages;
    }

    public int getPagesProcessed() {
        return pagesProcessed;
    }

    public void setPagesProcessed(int pagesProcessed) {
        this.pagesProcessed = pagesProcessed;
    }

    public int getQuestionsFound() {
        return questionsFound;
    }

    public void setQuestionsFound(int questionsFound) {
        this.questionsFound = questionsFound;
    }

    public String getUploadedBy() {
        return uploadedBy;
    }

    public void setUploadedBy(String uploadedBy) {
        this.uploadedBy = uploadedBy;
    }

    public int getPriority() {
        return priority;
    }

    public void setPriority(int priority) {
        this.priority = priority;
    }

    public String getPrioritizedBy() {
        return prioritizedBy;
    }

    public void setPrioritizedBy(String prioritizedBy) {
        this.prioritizedBy = prioritizedBy;
    }

    public OffsetDateTime getPrioritizedAt() {
        return prioritizedAt;
    }

    public void setPrioritizedAt(OffsetDateTime prioritizedAt) {
        this.prioritizedAt = prioritizedAt;
    }

    public String getProcessingStartedBy() {
        return processingStartedBy;
    }

    public void setProcessingStartedBy(String processingStartedBy) {
        this.processingStartedBy = processingStartedBy;
    }

    public OffsetDateTime getProcessingStartedAt() {
        return processingStartedAt;
    }

    public void setProcessingStartedAt(OffsetDateTime processingStartedAt) {
        this.processingStartedAt = processingStartedAt;
    }

    public boolean isPreviewConfirmed() {
        return previewConfirmed;
    }

    public void setPreviewConfirmed(boolean previewConfirmed) {
        this.previewConfirmed = previewConfirmed;
    }

    public String getPreviewConfirmedBy() {
        return previewConfirmedBy;
    }

    public void setPreviewConfirmedBy(String previewConfirmedBy) {
        this.previewConfirmedBy = previewConfirmedBy;
    }

    public OffsetDateTime getPreviewConfirmedAt() {
        return previewConfirmedAt;
    }

    public void setPreviewConfirmedAt(OffsetDateTime previewConfirmedAt) {
        this.previewConfirmedAt = previewConfirmedAt;
    }

    public String getOriginalFilePath() {
        return originalFilePath;
    }

    public void setOriginalFilePath(String originalFilePath) {
        this.originalFilePath = originalFilePath;
    }

    public String getOrientationSuggestions() {
        return orientationSuggestions;
    }

    public void setOrientationSuggestions(String orientationSuggestions) {
        this.orientationSuggestions = orientationSuggestions;
    }

    public OffsetDateTime getOrientationCheckedAt() {
        return orientationCheckedAt;
    }

    public void setOrientationCheckedAt(OffsetDateTime orientationCheckedAt) {
        this.orientationCheckedAt = orientationCheckedAt;
    }

    public OffsetDateTime getPaperQcChangedAt() {
        return paperQcChangedAt;
    }

    public void setPaperQcChangedAt(OffsetDateTime paperQcChangedAt) {
        this.paperQcChangedAt = paperQcChangedAt;
    }

    public OffsetDateTime getQuestionQcStartedAt() {
        return questionQcStartedAt;
    }

    public void setQuestionQcStartedAt(OffsetDateTime questionQcStartedAt) {
        this.questionQcStartedAt = questionQcStartedAt;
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
}
