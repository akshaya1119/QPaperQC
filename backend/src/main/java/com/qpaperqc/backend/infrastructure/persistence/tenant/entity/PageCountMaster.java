package com.qpaperqc.backend.infrastructure.persistence.tenant.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Expected InDesign/PDF page count for a given (Number of Questions, Paper Type) combination —
 * the fixed page-count budget the (not-yet-built) Export-to-InDesign/jumbling pipeline reads via
 * {@code PageCountMasterRepository.findByNumberOfQuestionsAndPaperType(...)}. Exact-match only, no
 * ranges — same catalog shape as every other master in this codebase.
 */
@Entity
@Table(name = "page_count_masters")
public class PageCountMaster {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @Column(name = "number_of_questions", nullable = false)
    private Integer numberOfQuestions;

    @Column(name = "paper_type", nullable = false)
    private String paperType;

    @Column(name = "expected_pages", nullable = false)
    private Integer expectedPages;

    @Column(name = "questions_per_page")
    private Integer questionsPerPage;

    /** Questions on each content page, page 1 first, comma-separated ("4,4,3") — the target layout; null: pages are filled by height. */
    @Column(name = "page_pattern")
    private String pagePattern;

    @Column(name = "template_file_path_one_row")
    private String templateFilePathOneRow;

    @Column(name = "template_file_path_two_row")
    private String templateFilePathTwoRow;

    @Column(name = "created_at", insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public UUID getId() {
        return id;
    }

    public Integer getNumberOfQuestions() {
        return numberOfQuestions;
    }

    public void setNumberOfQuestions(Integer numberOfQuestions) {
        this.numberOfQuestions = numberOfQuestions;
    }

    public String getPaperType() {
        return paperType;
    }

    public void setPaperType(String paperType) {
        this.paperType = paperType;
    }

    public Integer getExpectedPages() {
        return expectedPages;
    }

    public void setExpectedPages(Integer expectedPages) {
        this.expectedPages = expectedPages;
    }

    public Integer getQuestionsPerPage() {
        return questionsPerPage;
    }

    public String getPagePattern() {
        return pagePattern;
    }

    public void setPagePattern(String pagePattern) {
        this.pagePattern = pagePattern;
    }

    /** The page pattern as numbers, page 1 first — empty when none is set. */
    public java.util.List<Integer> getPagePatternSizes() {
        if (pagePattern == null || pagePattern.isBlank()) {
            return java.util.List.of();
        }
        return java.util.Arrays.stream(pagePattern.split(",")).map(String::trim).map(Integer::parseInt).toList();
    }

    public void setQuestionsPerPage(Integer questionsPerPage) {
        this.questionsPerPage = questionsPerPage;
    }

    public String getTemplateFilePathOneRow() {
        return templateFilePathOneRow;
    }

    public void setTemplateFilePathOneRow(String templateFilePathOneRow) {
        this.templateFilePathOneRow = templateFilePathOneRow;
    }

    public String getTemplateFilePathTwoRow() {
        return templateFilePathTwoRow;
    }

    public void setTemplateFilePathTwoRow(String templateFilePathTwoRow) {
        this.templateFilePathTwoRow = templateFilePathTwoRow;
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
