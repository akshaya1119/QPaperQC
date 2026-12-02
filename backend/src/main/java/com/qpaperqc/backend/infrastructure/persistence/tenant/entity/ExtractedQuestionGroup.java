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
 * One language's copy of a question group (a passage or a shared figure) found during extraction — see V42.
 */
@Entity
@Table(name = "extracted_question_groups")
public class ExtractedQuestionGroup {

    public static final String KIND_PASSAGE = "PASSAGE";
    public static final String KIND_FIGURE = "FIGURE";
    /** A section of a sectioned paper: heading = its label (e.g. "प्र.१ अ)"), passage text = its instruction. */
    public static final String KIND_SECTION = "SECTION";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "extraction_record_id", nullable = false)
    private ExtractionRecord extractionRecord;

    /** G1, G2, … in order of appearance — shared by both languages of a bilingual paper, and
     * matched by the questions' own {@code groupNumber}. */
    @Column(name = "group_number", nullable = false)
    private int groupNumber;

    @Column(name = "language")
    private String language;

    /** {@link #KIND_PASSAGE} (printed before its questions) or {@link #KIND_FIGURE} (a shared
     * figure printed after the group's first question). */
    @Column(name = "kind", nullable = false)
    private String kind;

    /** The instruction line as printed, e.g. "Read the poem and answer questions 41–44" — kept
     * verbatim; jumbling swaps only the question numbers in it. */
    @Column(name = "heading")
    private String heading;

    /** Full passage text with line breaks preserved — null for a FIGURE group. */
    @Column(name = "passage_text")
    private String passageText;

    @Column(name = "page_number")
    private Integer pageNumber;

    /** Cropped shared figure, when image capture was enabled for the manuscript. */
    @Column(name = "image_path")
    private String imagePath;

    public UUID getId() {
        return id;
    }

    public ExtractionRecord getExtractionRecord() {
        return extractionRecord;
    }

    public void setExtractionRecord(ExtractionRecord extractionRecord) {
        this.extractionRecord = extractionRecord;
    }

    public int getGroupNumber() {
        return groupNumber;
    }

    public void setGroupNumber(int groupNumber) {
        this.groupNumber = groupNumber;
    }

    public String getLanguage() {
        return language;
    }

    public void setLanguage(String language) {
        this.language = language;
    }

    public String getKind() {
        return kind;
    }

    public void setKind(String kind) {
        this.kind = kind;
    }

    public String getHeading() {
        return heading;
    }

    public void setHeading(String heading) {
        this.heading = heading;
    }

    public String getPassageText() {
        return passageText;
    }

    public void setPassageText(String passageText) {
        this.passageText = passageText;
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
}
