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

@Entity
@Table(name = "extracted_questions")
public class ExtractedQuestion {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "extraction_record_id", nullable = false)
    private ExtractionRecord extractionRecord;

    /** Position in the final concatenated (chunk-ordered) list — UUIDs aren't sortable. */
    @Column(name = "sequence_index", nullable = false)
    private int sequenceIndex;

    @Column(name = "question_number", nullable = false)
    private String questionNumber;

    @Column(name = "language")
    private String language;

    /** The language the text's script points to when it disagrees with {@link #language} (V50) —
     * Paper QC asks a person to change or keep the label; null once decided, or nothing to ask. */
    @Column(name = "script_language")
    private String scriptLanguage;

    /** When the text was last changed in Question QC (V50) — offered for a re-check when Question QC is done. */
    @Column(name = "question_qc_edited_at")
    private java.time.OffsetDateTime questionQcEditedAt;

    @Column(name = "question", nullable = false)
    private String question;

    @Column(name = "correct_answer")
    private String correctAnswer;

    /** Absolute page number (1-indexed) in the source manuscript this question was extracted
     * from — null if Gemini couldn't determine it. See {@code QuestionExtractionService}. */
    @Column(name = "page_number")
    private Integer pageNumber;

    /** Relative path to the cropped diagram/image Gemini associated with this question, if image
     * capture was enabled for this manuscript and a crop was produced — see V22 migration. */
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

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "extracted_question_options", joinColumns = @JoinColumn(name = "question_id"))
    @OrderColumn(name = "option_index")
    @Column(name = "option_text")
    private List<String> options = new ArrayList<>();

    /** The label/marker printed immediately before each option in the source manuscript (e.g.
     * "1", "A"), parallel to {@code options} by index — null entries where none was detected. In
     * its own table rather than reusing {@code extracted_question_options}: two separate
     * {@code @ElementCollection}s mapped to the same table would each manage their own row
     * lifecycle independently and duplicate rows on insert, not merge into one. Distinct from
     * {@link com.qpaperqc.backend.application.qc.QcPromptFormatting#optionLabel(int)}, which is a
     * computed A/B/C/D display label unrelated to what the source actually printed. Empty for
     * every question extracted before V24 — see OptionLabelConsistencyProcessor. */
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(name = "extracted_question_option_labels", joinColumns = @JoinColumn(name = "question_id"))
    @OrderColumn(name = "option_index")
    @Column(name = "option_label")
    private List<String> optionLabels = new ArrayList<>();

    public UUID getId() {
        return id;
    }

    public ExtractionRecord getExtractionRecord() {
        return extractionRecord;
    }

    public void setExtractionRecord(ExtractionRecord extractionRecord) {
        this.extractionRecord = extractionRecord;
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

    public String getScriptLanguage() {
        return scriptLanguage;
    }

    public void setScriptLanguage(String scriptLanguage) {
        this.scriptLanguage = scriptLanguage;
    }

    public java.time.OffsetDateTime getQuestionQcEditedAt() {
        return questionQcEditedAt;
    }

    public void setQuestionQcEditedAt(java.time.OffsetDateTime questionQcEditedAt) {
        this.questionQcEditedAt = questionQcEditedAt;
    }
}
