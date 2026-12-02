package com.qpaperqc.backend.infrastructure.persistence.tenant.entity;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * One question within a {@link MasterContentBatch} — a copy of an {@link ExtractedQuestion} as it
 * stood at transfer time. {@code qcApplied} is per-question: {@code false} for every row copied by
 * the stub "Transfer Data" action (it bypasses QC entirely), and is what will be set {@code true}
 * per-question once the real QC-correction workflow writes into this table instead.
 */
@Entity
@Table(name = "master_content_questions")
public class MasterContentQuestion {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "batch_id", nullable = false)
    private MasterContentBatch batch;

    /** The {@link ExtractedQuestion#getId()} this row was copied from, for traceability. */
    @Column(name = "source_question_id", nullable = false)
    private UUID sourceQuestionId;

    @Column(name = "sequence_index", nullable = false)
    private int sequenceIndex;

    @Column(name = "question_number", nullable = false)
    private String questionNumber;

    @Column(name = "language")
    private String language;

    @Column(name = "question", nullable = false)
    private String question;

    @Column(name = "correct_answer")
    private String correctAnswer;

    @Column(name = "page_number")
    private Integer pageNumber;

    @Column(name = "image_path")
    private String imagePath;

    /** The question group (G1, G2, …) this question belongs to — null for a standalone
     * question. Matches a group row's {@code groupNumber} in the same record — see V42. */
    @Column(name = "group_number")
    private Integer groupNumber;

    /** PAIRED (printed twice as a translated pair) or SINGLE (printed once, in one language) on a
     * bilingual paper; null when not recorded — see V43. */
    @Column(name = "layout")
    private String layout;

    /** LEFT / RIGHT — the printed column the question starts in; null when not recorded (V43). */
    @Column(name = "print_column")
    private String printColumn;

    @Column(name = "qc_applied", nullable = false)
    private boolean qcApplied;

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "master_content_question_options", joinColumns = @JoinColumn(name = "question_id"))
    @OrderColumn(name = "option_index")
    @Column(name = "option_text")
    private List<String> options = new ArrayList<>();

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "master_content_question_option_labels", joinColumns = @JoinColumn(name = "question_id"))
    @OrderColumn(name = "option_index")
    @Column(name = "option_label")
    private List<String> optionLabels = new ArrayList<>();

    public UUID getId() {
        return id;
    }

    public MasterContentBatch getBatch() {
        return batch;
    }

    public void setBatch(MasterContentBatch batch) {
        this.batch = batch;
    }

    public UUID getSourceQuestionId() {
        return sourceQuestionId;
    }

    public void setSourceQuestionId(UUID sourceQuestionId) {
        this.sourceQuestionId = sourceQuestionId;
    }

    public int getSequenceIndex() {
        return sequenceIndex;
    }

    public void setSequenceIndex(int sequenceIndex) {
        this.sequenceIndex = sequenceIndex;
    }

    public String getQuestionNumber() {
        return questionNumber;
    }

    public void setQuestionNumber(String questionNumber) {
        this.questionNumber = questionNumber;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public String getQuestion() {
        return question;
    }

    public void setQuestion(String question) {
        this.question = question;
    }

    public String getCorrectAnswer() {
        return correctAnswer;
    }

    public void setCorrectAnswer(String correctAnswer) {
        this.correctAnswer = correctAnswer;
    }

    public Integer getPageNumber() {
        return pageNumber;
    }

    public void setPageNumber(Integer pageNumber) {
        this.pageNumber = pageNumber;
    }

    public String getImagePath() {
        return imagePath;
    }

    public void setImagePath(String imagePath) {
        this.imagePath = imagePath;
    }

    public boolean isQcApplied() {
        return qcApplied;
    }

    public void setQcApplied(boolean qcApplied) {
        this.qcApplied = qcApplied;
    }

    public List<String> getOptions() {
        return options;
    }

    public void setOptions(List<String> options) {
        this.options = options;
    }

    public List<String> getOptionLabels() {
        return optionLabels;
    }

    public void setOptionLabels(List<String> optionLabels) {
        this.optionLabels = optionLabels;
    }

    public Integer getGroupNumber() {
        return groupNumber;
    }

    public void setGroupNumber(Integer groupNumber) {
        this.groupNumber = groupNumber;
    }

    public String getLayout() {
        return layout;
    }

    public void setLayout(String layout) {
        this.layout = layout;
    }

    public String getPrintColumn() {
        return printColumn;
    }

    public void setPrintColumn(String printColumn) {
        this.printColumn = printColumn;
    }
}
