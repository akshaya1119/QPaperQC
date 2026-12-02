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
 * One "Generate" click of the Question Jumbling Interface for a manuscript — append-only, same
 * "latest wins" pattern as {@link MasterContentBatch}/{@link IdmlImportBatch}: a re-generate
 * creates a new run rather than overwriting the previous one, so past copies stay auditable.
 * {@code logicType} is a plain validated string (not a DB enum) since more jumbling logics will be
 * added over time without a schema change.
 */
@Entity
@Table(name = "jumbling_runs")
public class JumblingRun {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @Column(name = "transaction_id", nullable = false)
    private String transactionId;

    @Column(name = "logic_type", nullable = false)
    private String logicType;

    /** Raw echo of the user's entered position sequence, e.g. "5,4,7,9,12" — the "seeding number"
     * for this logic; it fully determines every copy's page order together with the content page
     * count, so nothing else needs to be persisted for reproducibility/audit. */
    @Column(name = "position_sequence", nullable = false)
    private String positionSequence;

    /** Only set for logics that reorder questions within a page (e.g. "USER_DEFINED_PAGE_AND_
     * QUESTION_REORDER") — the raw echo of the second, independently-chained sequence, same role as
     * {@code positionSequence} but for the within-page axis. Null for page-only logics. */
    @Column(name = "question_position_sequence")
    private String questionPositionSequence;

    /** Only set for logics that reorder options within a question (Logic 3) — the raw echo of the
     * third, independently-chained sequence, expressed as option letters (e.g. "B,C") rather than
     * numbers. Null for logics that don't reorder options. */
    @Column(name = "option_position_sequence")
    private String optionPositionSequence;

    @Column(name = "copy_count", nullable = false)
    private int copyCount;

    @Column(name = "generated_by", nullable = false)
    private String generatedBy;

    @Column(name = "generated_at", insertable = false, updatable = false)
    private OffsetDateTime generatedAt;

    /** Null means not yet accepted. Set by {@code JumblingAcceptService} — same Administrator/
     * Operator roles as Generate, recorded for audit; persists across logout/login since it's read
     * back through {@code getLatest}, not held in any client-side-only state. */
    @Column(name = "accepted_by")
    private String acceptedBy;

    @Column(name = "accepted_at")
    private OffsetDateTime acceptedAt;

    @OneToMany(mappedBy = "run", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<JumblingRunCopy> copies = new ArrayList<>();

    public UUID getId() {
        return id;
    }

    public String getTransactionId() {
        return transactionId;
    }

    public void setTransactionId(String transactionId) {
        this.transactionId = transactionId;
    }

    public String getLogicType() {
        return logicType;
    }

    public void setLogicType(String logicType) {
        this.logicType = logicType;
    }

    public String getPositionSequence() {
        return positionSequence;
    }

    public void setPositionSequence(String positionSequence) {
        this.positionSequence = positionSequence;
    }

    public String getQuestionPositionSequence() {
        return questionPositionSequence;
    }

    public void setQuestionPositionSequence(String questionPositionSequence) {
        this.questionPositionSequence = questionPositionSequence;
    }

    public String getOptionPositionSequence() {
        return optionPositionSequence;
    }

    public void setOptionPositionSequence(String optionPositionSequence) {
        this.optionPositionSequence = optionPositionSequence;
    }

    public int getCopyCount() {
        return copyCount;
    }

    public void setCopyCount(int copyCount) {
        this.copyCount = copyCount;
    }

    public String getGeneratedBy() {
        return generatedBy;
    }

    public void setGeneratedBy(String generatedBy) {
        this.generatedBy = generatedBy;
    }

    public OffsetDateTime getGeneratedAt() {
        return generatedAt;
    }

    public String getAcceptedBy() {
        return acceptedBy;
    }

    public void setAcceptedBy(String acceptedBy) {
        this.acceptedBy = acceptedBy;
    }

    public OffsetDateTime getAcceptedAt() {
        return acceptedAt;
    }

    public void setAcceptedAt(OffsetDateTime acceptedAt) {
        this.acceptedAt = acceptedAt;
    }

    public List<JumblingRunCopy> getCopies() {
        return copies;
    }

    public void addCopy(JumblingRunCopy copy) {
        copy.setRun(this);
        copies.add(copy);
    }
}
