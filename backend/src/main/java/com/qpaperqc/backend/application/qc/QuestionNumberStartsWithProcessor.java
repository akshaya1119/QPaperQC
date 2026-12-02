package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Error Rule Master catalog entry "Question Number starts with" — checked per language on a bilingual paper. */
@Component
public class QuestionNumberStartsWithProcessor implements QcRuleProcessor {

    @Override
    public String ruleName() {
        return "Question Number starts with";
    }

    @Override
    public String explanation() {
        return """
                Checks that each language's first question number is the number you enter as the parameter (e.g. 1). Also reports question numbers that aren't numeric.
                Needs: a parameter. Exact check (no AI).""";
    }

    @Override
    public boolean requiresParameter() {
        return true;
    }

    @Override
    public List<DetectedQcError> process(List<ExtractedQuestion> questions, Integer parameter, QcProcessingContext context, boolean visualVerification) {
        List<DetectedQcError> errors = new ArrayList<>();

        // A sectioned paper: every section should start at the given number.
        if (QcSectionNumbers.isSectioned(questions)) {
            for (Map.Entry<String, List<ExtractedQuestion>> entry : QcQuestionGrouping.groupByLanguage(questions).entrySet()) {
                context.markLanguageChecked(entry.getKey());
                errors.addAll(QcSectionNumbers.startErrors(entry.getValue(), entry.getKey(), parameter));
            }
            return errors;
        }

        for (Map.Entry<String, List<ExtractedQuestion>> entry : QcQuestionGrouping.groupByLanguage(questions).entrySet()) {
            String language = entry.getKey();
            List<ExtractedQuestion> group = entry.getValue();
            context.markLanguageChecked(language);

            List<String> nonNumeric = QcQuestionGrouping.findNonNumeric(group);
            if (!nonNumeric.isEmpty()) {
                errors.add(DetectedQcError.documentLevel(language, "NON_NUMERIC",
                        "Following questions have non numeric numbers: " + String.join(", ", nonNumeric),
                        null, null));
                continue;
            }

            ExtractedQuestion minQuestion = null;
            int min = Integer.MAX_VALUE;
            for (ExtractedQuestion q : group) {
                int value = Integer.parseInt(q.getQuestionNumber().trim());
                if (value < min) {
                    min = value;
                    minQuestion = q;
                }
            }

            if (minQuestion != null && min != parameter) {
                String description = "Questions number starts with = " + min
                        + " does not match the Parameter (" + parameter + ")";
                errors.add(DetectedQcError.forQuestion(minQuestion.getQuestionNumber(), minQuestion.getId(), language,
                        "SEQUENCE", description, String.valueOf(parameter), String.valueOf(min)));
            }
        }
        return errors;
    }
}
