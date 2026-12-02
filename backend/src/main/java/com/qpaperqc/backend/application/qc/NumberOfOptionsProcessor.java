package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Error Rule Master catalog entry "Number of Options" — fully deterministic, no LLM call needed:
 * every extracted question's option count must match the run's selected Paper Config's Number of
 * Options. Checked question-by-question rather than per-language group, so a bilingual paper is
 * naturally covered — each question already carries its own {@code language}.
 */
@Component
public class NumberOfOptionsProcessor implements QcRuleProcessor {

    @Override
    public String ruleName() {
        return "Number of Options";
    }

    @Override
    public String explanation() {
        return """
                Checks that every question has exactly the Number of Options set in the selected Paper Config.
                Needs: a Paper Config. Exact check (no AI).""";
    }

    @Override
    public boolean requiresParameter() {
        return false;
    }

    @Override
    public List<DetectedQcError> process(List<ExtractedQuestion> questions, Integer parameter,
                                          QcProcessingContext context, boolean visualVerification) {
        List<DetectedQcError> errors = new ArrayList<>();

        if (context.paperConfig() == null) {
            errors.add(DetectedQcError.documentLevel(null, "PAPER_CONFIG_MISSING",
                    "Paper Config not selected for this run — cannot determine the expected number of options.",
                    null, null));
            return errors;
        }
        int expected = context.paperConfig().getNumberOfOptions();

        for (ExtractedQuestion question : questions) {
            context.markLanguageChecked(question.getLanguage() != null ? question.getLanguage() : "UNSPECIFIED");
            int actual = question.getOptions().size();
            if (actual != expected) {
                String description = "Question " + question.getQuestionNumber() + " (" + question.getLanguage()
                        + ") has " + actual + " option(s), Paper Config expects " + expected + ".";
                errors.add(DetectedQcError.forQuestion(question.getQuestionNumber(), question.getId(),
                        question.getLanguage(), "OPTION_COUNT_MISMATCH", description,
                        String.valueOf(expected), String.valueOf(actual)));
            }
        }
        return errors;
    }
}
