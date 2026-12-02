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

/**
 * One "Transfer Data" click for a manuscript — append-only, mirroring
 * {@link ExtractionRecord}'s pattern exactly: never updated or deleted, the latest one per
 * manuscript is what every downstream reader (eventually, InDesign export/jumbling) queries.
 */
@Entity
@Table(name = "master_content_batches")
public class MasterContentBatch {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @Column(name = "transaction_id", nullable = false)
    private String transactionId;

    @Column(name = "program_id", nullable = false)
    private UUID programId;

    @Column(name = "paper_config_id", nullable = false)
    private UUID paperConfigId;

    @Column(name = "transferred_at", insertable = false, updatable = false)
    private OffsetDateTime transferredAt;

    @Column(name = "transferred_by", nullable = false)
    private String transferredBy;

    /** Font size the manuscript was last exported to IDML with — null means the template's 12 pt. */
    @Column(name = "idml_font_size")
    private Double idmlFontSize;

    /** Columns a single-language paper was last exported to IDML in — null means one column. */
    @Column(name = "idml_columns")
    private String idmlColumns;

    /** Export to IDML spacing (points), null = standard: after the question text, after the options, between options. */
    @Column(name = "idml_space_after_question")
    private Double idmlSpaceAfterQuestion;

    @Column(name = "idml_space_after_options")
    private Double idmlSpaceAfterOptions;

    @Column(name = "idml_space_between_options")
    private Double idmlSpaceBetweenOptions;

    /** "Questions on each page" for this manuscript: null = follow Page Count Master, "" = none (filled by height). */
    @Column(name = "idml_page_pattern")
    private String idmlPagePattern;

    /** Bilingual: the Hindi column's font size (null = same as the English size, {@code idmlFontSize}). */
    @Column(name = "idml_other_font_size")
    private Double idmlOtherFontSize;

    public Double getIdmlOtherFontSize() {
        return idmlOtherFontSize;
    }

    public void setIdmlOtherFontSize(Double idmlOtherFontSize) {
        this.idmlOtherFontSize = idmlOtherFontSize;
    }

    public String getIdmlPagePattern() {
        return idmlPagePattern;
    }

    public void setIdmlPagePattern(String idmlPagePattern) {
        this.idmlPagePattern = idmlPagePattern;
    }

    public Double getIdmlSpaceAfterQuestion() {
        return idmlSpaceAfterQuestion;
    }

    public void setIdmlSpaceAfterQuestion(Double idmlSpaceAfterQuestion) {
        this.idmlSpaceAfterQuestion = idmlSpaceAfterQuestion;
    }

    public Double getIdmlSpaceAfterOptions() {
        return idmlSpaceAfterOptions;
    }

    public void setIdmlSpaceAfterOptions(Double idmlSpaceAfterOptions) {
        this.idmlSpaceAfterOptions = idmlSpaceAfterOptions;
    }

    public Double getIdmlSpaceBetweenOptions() {
        return idmlSpaceBetweenOptions;
    }

    public void setIdmlSpaceBetweenOptions(Double idmlSpaceBetweenOptions) {
        this.idmlSpaceBetweenOptions = idmlSpaceBetweenOptions;
    }

    @OneToMany(mappedBy = "batch", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("sequenceIndex ASC")
    private List<MasterContentQuestion> questions = new ArrayList<>();

    /** Passage / shared-figure groups carried over from extraction — see V42. */
    @OneToMany(mappedBy = "batch", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("groupNumber ASC")
    private List<MasterContentQuestionGroup> groups = new ArrayList<>();

    public UUID getId() {
        return id;
    }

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

    public UUID getPaperConfigId() {
        return paperConfigId;
    }

    public void setPaperConfigId(UUID paperConfigId) {
        this.paperConfigId = paperConfigId;
    }

    public OffsetDateTime getTransferredAt() {
        return transferredAt;
    }

    public String getTransferredBy() {
        return transferredBy;
    }

    public void setTransferredBy(String transferredBy) {
        this.transferredBy = transferredBy;
    }

    public List<MasterContentQuestion> getQuestions() {
        return questions;
    }

    public void addQuestion(MasterContentQuestion question) {
        question.setBatch(this);
        questions.add(question);
    }

    public List<MasterContentQuestionGroup> getGroups() {
        return groups;
    }

    public void addGroup(MasterContentQuestionGroup group) {
        group.setBatch(this);
        groups.add(group);
    }

    public Double getIdmlFontSize() {
        return idmlFontSize;
    }

    public void setIdmlFontSize(Double idmlFontSize) {
        this.idmlFontSize = idmlFontSize;
    }

    public String getIdmlColumns() {
        return idmlColumns;
    }

    public void setIdmlColumns(String idmlColumns) {
        this.idmlColumns = idmlColumns;
    }
}
