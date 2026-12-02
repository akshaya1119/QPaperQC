package com.qpaperqc.backend.infrastructure.persistence.tenant.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/** One row per rule selected for a run, plus the whole-number parameter (if any) it was run with —
 * {@code verdict} is NOT_AUTOMATED if no {@code QcRuleProcessor} was registered under that rule's
 * exact name, otherwise PASS/FAIL depending on whether the processor returned any errors. */
@Entity
@Table(name = "manuscript_qc_run_rules")
public class ManuscriptQcRunRule {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id")
    private UUID id;

    @Column(name = "run_id", nullable = false)
    private UUID runId;

    @Column(name = "rule_id", nullable = false)
    private UUID ruleId;

    @Column(name = "rule_name", nullable = false)
    private String ruleName;

    @Column(name = "parameter")
    private Integer parameter;

    @Column(name = "verdict", nullable = false)
    private String verdict;

    /** Whether this rule ran with the manuscript's source PDF attached (only meaningful for rules
     * where {@link com.qpaperqc.backend.application.qc.QcRuleProcessor#supportsVisualVerification()}
     * is true) — recorded for the same reason parameter is: two runs of the same rule can produce
     * different results depending on this choice, and an audit should be able to tell which mode
     * produced a given run's errors. */
    @Column(name = "visual", nullable = false)
    private boolean visual;

    /** Wall-clock time this rule's processor took — null for runs recorded before V40. */
    @Column(name = "duration_ms")
    private Long durationMs;

    /** Comma-separated language groups the rule examined, in encounter order (e.g.
     * "ENGLISH,HINDI") — null for runs recorded before V41. */
    @Column(name = "languages_checked")
    private String languagesChecked;

    public UUID getId() {
        return id;
    }

    public UUID getRunId() {
        return runId;
    }

    public void setRunId(UUID runId) {
        this.runId = runId;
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
        this.ruleName = ruleName;
    }

    public Integer getParameter() {
        return parameter;
    }

    public void setParameter(Integer parameter) {
        this.parameter = parameter;
    }

    public String getVerdict() {
        return verdict;
    }

    public void setVerdict(String verdict) {
        this.verdict = verdict;
    }

    public boolean isVisual() {
        return visual;
    }

    public void setVisual(boolean visual) {
        this.visual = visual;
    }

    public Long getDurationMs() {
        return durationMs;
    }

    public void setDurationMs(Long durationMs) {
        this.durationMs = durationMs;
    }

    public String getLanguagesChecked() {
        return languagesChecked;
    }

    public void setLanguagesChecked(String languagesChecked) {
        this.languagesChecked = languagesChecked;
    }
}
