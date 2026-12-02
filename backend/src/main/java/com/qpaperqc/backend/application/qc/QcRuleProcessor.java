package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;

import java.util.List;

/**
 * One implementation per Error Rule Master catalog entry. Since the catalog is just Name +
 * Description (no rule_type/parameters to dispatch on), {@link #ruleName()} must match an
 * {@code error_rule_masters.rule_name} value exactly — {@link QcRuleProcessorRegistry} looks
 * processors up by that exact string at run time. Add a new {@code @Component} implementing this
 * interface for each new rule the catalog gets; nothing else in the run orchestration, persistence,
 * or frontend needs to change.
 *
 * <p>{@code parameter} is whatever whole number the operator typed in on the Error Processing
 * screen for this rule, or {@code null} if they left it blank. Unlike the framework's earlier,
 * fully-hands-off design, a rule that needs a parameter now declares that up front via
 * {@link #requiresParameter()} — the service checks every selected rule's declaration *before*
 * creating a run at all, and rejects the whole request (naming every rule missing a required
 * parameter) rather than letting each one fail individually mid-run. {@code process(...)} can
 * still assume it will never be called with a required parameter missing.
 */
public interface QcRuleProcessor {

    String ruleName();

    boolean requiresParameter();

    /** True for a rule that can optionally attach the manuscript's source PDF (e.g. Duplicate
     * question, so it can tell apart questions that share text but differ by diagram) — governs
     * whether the Error Processing screen offers the "Include manuscript images" toggle for this
     * rule at all. False (the default) means {@code visualVerification} is always false when this
     * processor's {@link #process} is called. */
    default boolean supportsVisualVerification() {
        return false;
    }

    /**
     * Plain-language explanation of what this rule checks and how — shown behind the ⓘ button on
     * the Error Processing screen. Lives with the code (not in the Error Rule Master description an
     * Administrator types) so it stays accurate whenever the rule's logic changes.
     */
    default String explanation() {
        return null;
    }

    List<DetectedQcError> process(List<ExtractedQuestion> questions, Integer parameter, QcProcessingContext context,
                                   boolean visualVerification);
}
