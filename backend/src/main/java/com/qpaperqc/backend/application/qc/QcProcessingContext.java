package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestionGroup;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PaperConfigMaster;
import org.slf4j.MDC;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Run-level context a {@link QcRuleProcessor} needs beyond the extracted questions themselves —
 * e.g. the manuscript's assigned subject name (for "Questions from subject") or the run id and
 * acting user (for rules that log a second-pass LLM verification via {@link QcSecondPassVerifier}).
 * Extend this rather than widening {@link QcRuleProcessor#process} again for the next rule that
 * needs one more piece of context.
 *
 * <p>{@code manuscriptLanguage} is the Paper Language selected at Receiving Manuscript time
 * (e.g. "ENGLISH", "BILINGUAL") — used by "All question must be in same language" to catch the
 * case where an entire monolingual submission was extracted under a mistaken language assumption
 * (a monolingual paper's extraction prompt is TOLD which language to assume, it isn't judged
 * independently the way a bilingual paper's per-column language is).
 *
 * <p>{@code paperConfig} is the Paper Config selected for this run, if any — nullable, since the
 * column backing it on the run is nullable for backward compatibility with runs that predate that
 * feature. Rules that depend on it (e.g. "Number of Questions", "Paper Type", "Number of Options")
 * must handle {@code null} themselves rather than assume the frontend's selection requirement is
 * the only way to reach this code path.
 */
public record QcProcessingContext(String transactionId, UUID runId, String subjectName, String actorUsername,
                                   String manuscriptLanguage, PaperConfigMaster paperConfig,
                                   QcRunProgressStore progressStore, Set<String> checkedLanguages,
                                   List<ExtractedQuestionGroup> questionGroups) {

    /**
     * The passage / shared figure of group {@code groupNumber} in this language — else any language's
     * copy (a monolingual paper's group may carry no language), else null. Rules that judge a
     * question's content use it so a question based on a passage is judged against that passage.
     */
    public ExtractedQuestionGroup questionGroup(int groupNumber, String language) {
        ExtractedQuestionGroup fallback = null;
        for (ExtractedQuestionGroup group : questionGroups) {
            if (group.getGroupNumber() != groupNumber) {
                continue;
            }
            if (language != null && language.equalsIgnoreCase(group.getLanguage())) {
                return group;
            }
            if (fallback == null) {
                fallback = group;
            }
        }
        return fallback;
    }

    /**
     * Every processor calls this for each language group it actually examines (after any "nothing
     * to check here" skip) — so a report can show "Hindi: checked, 0 errors" distinctly from a
     * language a rule skipped. {@link #checkedLanguages} is reset by ManuscriptQcService before each
     * rule (rules run sequentially on one thread). Also tags the thread's log context, so each
     * Gemini call's audit line names the language it served.
     */
    public void markLanguageChecked(String language) {
        checkedLanguages.add(language);
        MDC.put(GeminiQcClient.MDC_LANGUAGE, language);
    }
}
