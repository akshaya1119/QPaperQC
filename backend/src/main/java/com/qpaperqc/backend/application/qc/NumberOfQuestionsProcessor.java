package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Error Rule Master catalog entry "Number of Questions" — checked per language on a bilingual
 * paper. The expected count comes from the run's selected Paper Config (not a manually-typed
 * parameter, as this rule originally worked) — a monolingual paper is just the one-group case of
 * the same per-language loop.
 */
@Component
public class NumberOfQuestionsProcessor implements QcRuleProcessor {

    public static final String RULE_NAME = "Number of Questions";

    @Override
    public String ruleName() {
        return RULE_NAME;
    }

    @Override
    public String explanation() {
        return """
                Checks that the number of questions extracted matches the Number of Questions in the selected Paper Config — counted per language on a bilingual paper. On a paper with single-language sections (e.g. Hindi / English / Sanskrit / Urdu options) it counts the distinct question numbers instead, so enter the highest question number.
                Needs: a Paper Config. Exact check (no AI).""";
    }

    /**
     * What this rule counts, for display (Paper QC's "Found"): the distinct question numbers on a
     * paper with single-language sections, else the questions in each language.
     */
    public static Map<String, Integer> foundCounts(List<ExtractedQuestion> questions) {
        Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        if (questions.stream().anyMatch(q -> "SINGLE".equals(q.getLayout()))) {
            counts.put("Distinct question numbers", (int) questions.stream()
                    .map(ExtractedQuestion::getQuestionNumber).map(String::trim).distinct().count());
            return counts;
        }
        QcQuestionGrouping.groupByLanguage(questions).forEach((language, list) -> counts.put(language, list.size()));
        return counts;
    }

    @Override
    public boolean requiresParameter() {
        return false;
    }

    @Override
    public List<DetectedQcError> process(List<ExtractedQuestion> questions, Integer parameter, QcProcessingContext context, boolean visualVerification) {
        List<DetectedQcError> errors = new ArrayList<>();

        if (context.paperConfig() == null) {
            errors.add(DetectedQcError.documentLevel(null, "PAPER_CONFIG_MISSING",
                    "Paper Config not selected for this run — cannot determine the expected number of questions.",
                    null, null));
            return errors;
        }
        int expected = context.paperConfig().getNumberOfQuestions();

        // A mixed-format bilingual paper (some sections printed once, in one language) has fewer
        // questions in each language than in the paper — so count distinct question numbers instead.
        boolean mixedLayout = questions.stream().anyMatch(q -> "SINGLE".equals(q.getLayout()));
        if (mixedLayout) {
            long distinct = questions.stream().map(ExtractedQuestion::getQuestionNumber).map(String::trim).distinct().count();
            QcQuestionGrouping.groupByLanguage(questions).keySet().forEach(context::markLanguageChecked);
            if (distinct != expected) {
                String description = "Total Extracted Questions = " + distinct + " (distinct question numbers across all "
                        + "languages) does not match the Paper Config's Number of Questions (" + expected + ")";
                errors.add(DetectedQcError.documentLevel(null, "COUNT", description,
                        String.valueOf(expected), String.valueOf(distinct)));
            }
            return errors;
        }

        for (Map.Entry<String, List<ExtractedQuestion>> entry : QcQuestionGrouping.groupByLanguage(questions).entrySet()) {
            String language = entry.getKey();
            int count = entry.getValue().size();
            context.markLanguageChecked(language);
            if (count != expected) {
                String description = "Total Extracted Questions (" + language + ") = " + count
                        + " does not match the Paper Config's Number of Questions (" + expected + ")";
                errors.add(DetectedQcError.documentLevel(language, "COUNT", description,
                        String.valueOf(expected), String.valueOf(count)));
            }
        }
        return errors;
    }
}
