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
@Table(name = "paper_config_masters")
public class PaperConfigMaster {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "paper_config_id")
    private UUID paperConfigId;

    @Column(name = "code", nullable = false, unique = true)
    private String code;

    @Column(name = "config_name", nullable = false)
    private String configName;

    @Column(name = "number_of_questions", nullable = false)
    private Integer numberOfQuestions;

    @Column(name = "number_of_options", nullable = false)
    private Integer numberOfOptions;

    @Column(name = "paper_type", nullable = false)
    private String paperType;

    /** The expected extracted language(s), used by the "Paper Type" QC rule — a single language
     * name when {@code paperType} is SINGLE (e.g. "ENGLISH"), comma-separated when BILINGUAL (e.g.
     * "ENGLISH,HINDI"). Stays a generic column (no schema change) since the meaning is enforced in
     * application code, not the database. */
    @Column(name = "field1")
    private String field1;

    /** Generic, name TBD — see V25 migration comment. */
    @Column(name = "field2")
    private String field2;

    @Column(name = "created_at", insertable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    public UUID getPaperConfigId() {
        return paperConfigId;
    }

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

    public String getConfigName() {
        return configName;
    }

    public void setConfigName(String configName) {
        this.configName = configName;
    }

    public Integer getNumberOfQuestions() {
        return numberOfQuestions;
    }

    public void setNumberOfQuestions(Integer numberOfQuestions) {
        this.numberOfQuestions = numberOfQuestions;
    }

    public Integer getNumberOfOptions() {
        return numberOfOptions;
    }

    public void setNumberOfOptions(Integer numberOfOptions) {
        this.numberOfOptions = numberOfOptions;
    }

    public String getPaperType() {
        return paperType;
    }

    public void setPaperType(String paperType) {
        this.paperType = paperType;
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
