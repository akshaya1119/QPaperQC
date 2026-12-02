package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Error Rule Master catalog entry "Option Order" — three checks, all fully deterministic (no
 * Gemini call), all working purely off {@link ExtractedQuestion#getOptionLabels()}, the literal
 * marker captured per option during extraction (V24) — not
 * {@link QcPromptFormatting#optionLabel(int)}, which is just a computed A/B/C/D display label used
 * elsewhere in QC prompts and unrelated to what the source manuscript actually printed:
 *
 * <ol>
 *   <li><b>Scheme consistency</b>: every question in the paper must use the same labeling scheme
 *   (e.g. all "1, 2, 3, 4" or all "A, B, C, D"), never mixed, checked independently per language.
 *   <li><b>Sequential numbering</b>: within one question, its own labels must be a proper
 *   consecutive sequence starting from the natural first value for its scheme (1, 2, 3… or A, B,
 *   C…) — catches a gap like "1, 2, 4, 5" or "A, C, D, E".
 *   <li><b>Cross-language matching</b>: on a bilingual paper, the same question number's labels
 *   must be identical across languages — catches e.g. the English column using A/B/C/D while the
 *   Hindi column for the very same question uses 1/2/3/4.
 * </ol>
 *
 * <p>Manuscripts extracted before V24 have no captured labels at all — anything with no usable
 * label data is silently skipped (nothing to check), never reported as a violation. Distinct from
 * the unrelated {@code "OPTION_ORDER"} {@code issueType} string {@link GrammarCheckProcessor}
 * emits (about a pinned option like "All of the above" not being last) — this rule uses its own
 * category per check ({@code OPTION_LABEL_INCONSISTENT}, {@code OPTION_LABEL_NOT_SEQUENTIAL},
 * {@code OPTION_LABEL_LANGUAGE_MISMATCH}) to avoid conflating any of them in the error log.
 */
@Component
public class OptionLabelConsistencyProcessor implements QcRuleProcessor {

    private static final Pattern NUMERIC = Pattern.compile("\\d+");
    private static final Pattern ALPHABETIC = Pattern.compile("[A-Za-z]");

    @Override
    public String ruleName() {
        return "Option Order";
    }

    @Override
    public String explanation() {
        return """
                Checks the option labels as printed: (1) every question uses the same scheme — all A, B, C, D or all 1, 2, 3, 4; (2) each question's labels run in order with no gaps — not A, C, D; (3) on a bilingual paper, a question's labels are the same in both languages.
                Exact check (no AI).""";
    }

    @Override
    public boolean requiresParameter() {
        return false;
    }

    @Override
    public List<DetectedQcError> process(List<ExtractedQuestion> questions, Integer parameter, QcProcessingContext context, boolean visualVerification) {
        List<DetectedQcError> errors = new ArrayList<>();

        for (Map.Entry<String, List<ExtractedQuestion>> entry : QcQuestionGrouping.groupByLanguage(questions).entrySet()) {
            String language = entry.getKey();
            List<ExtractedQuestion> group = entry.getValue();
            if (group.isEmpty()) {
                continue;
            }
            context.markLanguageChecked(language);

            context.progressStore().phase(context.runId(),
                    "Checking " + language + " (" + group.size() + " questions) for option-labeling consistency…");

            String expectedStyle = null;
            for (ExtractedQuestion question : group) {
                List<String> labels = question.getOptionLabels();
                String style = classifyStyle(labels);
                if (style == null) {
                    continue; // no label data for this question — nothing to compare
                }
                if (expectedStyle == null) {
                    expectedStyle = style; // first classifiable question in this language establishes the paper's style
                }
                if (!style.equals(expectedStyle)) {
                    String description = "Question " + question.getQuestionNumber() + " (" + language
                            + ") uses a different option-labeling scheme (" + style + ") than the rest of the paper ("
                            + expectedStyle + ").";
                    errors.add(DetectedQcError.forQuestion(question.getQuestionNumber(), question.getId(), language,
                            "OPTION_LABEL_INCONSISTENT", description, expectedStyle, style));
                    continue; // wrong scheme entirely — checking its internal sequence too would be noise
                }

                List<String> expectedLabels = expectedSequentialLabels(style, labels.size());
                if (!expectedLabels.isEmpty() && !labelsMatch(labels, expectedLabels)) {
                    String description = "Question " + question.getQuestionNumber() + " (" + language
                            + ") option labels are not sequential: found [" + String.join(", ", displayLabels(labels))
                            + "], expected [" + String.join(", ", expectedLabels) + "].";
                    errors.add(DetectedQcError.forQuestion(question.getQuestionNumber(), question.getId(), language,
                            "OPTION_LABEL_NOT_SEQUENTIAL", description,
                            String.join(",", expectedLabels), String.join(",", displayLabels(labels))));
                }
            }
        }

        errors.addAll(checkCrossLanguageMatch(questions));
        return errors;
    }

    /** For a bilingual paper, the same question number's option labels must match exactly across
     * every language it appears in — the first language encountered for a question number is the
     * reference every other language's occurrence is compared against. A monolingual paper has
     * only one language per question number, so this naturally reports nothing. */
    private List<DetectedQcError> checkCrossLanguageMatch(List<ExtractedQuestion> questions) {
        List<DetectedQcError> errors = new ArrayList<>();
        Map<String, ExtractedQuestion> referenceByQuestionNumber = new LinkedHashMap<>();

        for (ExtractedQuestion question : questions) {
            List<String> labels = question.getOptionLabels();
            if (labels == null || labels.isEmpty() || labels.stream().allMatch(l -> l == null || l.isBlank())) {
                continue; // no label data for this question — nothing to compare
            }

            ExtractedQuestion reference = referenceByQuestionNumber.get(question.getQuestionNumber());
            if (reference == null) {
                referenceByQuestionNumber.put(question.getQuestionNumber(), question);
                continue;
            }
            if (reference.getLanguage() != null && reference.getLanguage().equals(question.getLanguage())) {
                continue; // same language, e.g. a duplicate row — not a cross-language case
            }

            if (!labelsMatch(labels, reference.getOptionLabels())) {
                String description = "Question " + question.getQuestionNumber() + " option labels differ between "
                        + reference.getLanguage() + " [" + String.join(", ", displayLabels(reference.getOptionLabels()))
                        + "] and " + question.getLanguage() + " [" + String.join(", ", displayLabels(labels)) + "].";
                errors.add(new DetectedQcError(question.getQuestionNumber(), question.getId(), reference.getId(),
                        question.getLanguage(), "OPTION_LABEL_LANGUAGE_MISMATCH", null, null, description,
                        String.join(",", displayLabels(reference.getOptionLabels())), String.join(",", displayLabels(labels))));
            }
        }
        return errors;
    }

    /** Classifies a question's option-labeling style from its first captured label — null if no
     * usable label data exists for this question (extracted before V24, or the source genuinely
     * had none). */
    private String classifyStyle(List<String> labels) {
        if (labels == null || labels.isEmpty()) {
            return null;
        }
        String first = firstNonBlank(labels);
        if (first == null) {
            return null;
        }
        if (NUMERIC.matcher(first).matches()) {
            return "NUMERIC (1, 2, 3…)";
        }
        if (ALPHABETIC.matcher(first).matches()) {
            return "ALPHABETIC (A, B, C…)";
        }
        return "OTHER";
    }

    /** The consecutive sequence a question's labels should form for its style, starting from the
     * natural first value — empty if the style has no well-defined sequence (e.g. "OTHER"). */
    private List<String> expectedSequentialLabels(String style, int count) {
        List<String> expected = new ArrayList<>();
        if (style.startsWith("NUMERIC")) {
            for (int i = 1; i <= count; i++) {
                expected.add(String.valueOf(i));
            }
        } else if (style.startsWith("ALPHABETIC")) {
            for (int i = 0; i < count; i++) {
                expected.add(String.valueOf((char) ('A' + i)));
            }
        }
        return expected;
    }

    private boolean labelsMatch(List<String> actual, List<String> expected) {
        if (actual == null || expected == null || actual.size() != expected.size()) {
            return false;
        }
        for (int i = 0; i < actual.size(); i++) {
            String a = actual.get(i) == null ? "" : actual.get(i).trim();
            String e = expected.get(i) == null ? "" : expected.get(i).trim();
            if (!a.equalsIgnoreCase(e)) {
                return false;
            }
        }
        return true;
    }

    private String firstNonBlank(List<String> labels) {
        for (String label : labels) {
            if (label != null && !label.isBlank()) {
                return label.trim();
            }
        }
        return null;
    }

    private List<String> displayLabels(List<String> labels) {
        List<String> display = new ArrayList<>();
        for (String label : labels) {
            display.add(label == null || label.isBlank() ? "?" : label.trim());
        }
        return display;
    }
}
