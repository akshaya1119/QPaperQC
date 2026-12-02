package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * Error Rule Master catalog entry "All Option in same Language" (renamed from "All options to a
 * question must be in same language" — same rule, shorter name) — every
 * option of a question, plus the question stem itself, must all be written in the same language
 * (the language the question is recorded under). Checked independently per language on a
 * bilingual paper, same as every other per-language rule here.
 *
 * <p>LLM-based: distinguishing "this option is genuinely in a different language" from "this
 * option legitimately contains an embedded technical term/proper noun in another script" needs
 * judgment a plain Unicode-script check can't make reliably — see the discussion in project
 * memory before implementing this rule. Could be revisited as a deterministic script-based check
 * (reusing ErrorReportExportService's splitByScript/Script classification) if this proves too
 * costly or too slow in practice; the trade-off is losing that nuance and being unable to
 * distinguish Hindi from Marathi (same Devanagari script).
 */
@Component
public class AllOptionsSameLanguageProcessor implements QcRuleProcessor {

    private final GeminiQcClient geminiQcClient;
    private final QcSecondPassVerifier secondPassVerifier;

    public AllOptionsSameLanguageProcessor(GeminiQcClient geminiQcClient, QcSecondPassVerifier secondPassVerifier) {
        this.geminiQcClient = geminiQcClient;
        this.secondPassVerifier = secondPassVerifier;
    }

    @Override
    public String ruleName() {
        return "All Option in same Language";
    }

    @Override
    public String explanation() {
        return """
                Checks that a question and all of its options are written in the language the question is recorded under — e.g. no option typed in English inside a Hindi question. Technical terms and names borrowed from another language are allowed.
                Checked separately for each language. Uses AI.""";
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

            QcQuestionKeys keys = QcQuestionKeys.of(group);

            context.progressStore().phase(context.runId(),
                    "Analyzing " + language + " (" + group.size() + " questions) for option language mismatches…");
            String userText = QcPromptFormatting.formatWithOptions(group, keys);
            JsonNode result = geminiQcClient.call(firstPassSystemPrompt(language), userText, firstPassSchema());

            List<JsonNode> candidateNodes = new ArrayList<>();
            result.path("findings").forEach(candidateNodes::add);

            for (int i = 0; i < candidateNodes.size(); i++) {
                JsonNode candidateNode = candidateNodes.get(i);
                ExtractedQuestion question = keys.find(candidateNode.path("questionKey").asString(null));
                if (question == null) {
                    continue;
                }

                List<String> mismatchedOptions = StreamSupport
                        .stream(candidateNode.path("mismatchedOptions").spliterator(), false)
                        .map(JsonNode::asString)
                        .collect(Collectors.toList());
                String believedLanguage = candidateNode.path("believedLanguage").asString("");
                String reason = candidateNode.path("reason").asString("");

                context.progressStore().phase(context.runId(), "Verifying candidate " + (i + 1) + " of "
                        + candidateNodes.size() + ": Q" + question.getQuestionNumber() + "…");

                Map<String, Object> candidate = new LinkedHashMap<>();
                candidate.put("language", language);
                candidate.put("questionNumber", question.getQuestionNumber());
                candidate.put("mismatchedOptions", mismatchedOptions);
                candidate.put("believedLanguage", believedLanguage);
                candidate.put("reason", reason);

                boolean confirmed = secondPassVerifier.confirm(context, ruleName(), candidate,
                        secondPassSystemPrompt(language), secondPassUserText(question));
                if (!confirmed) {
                    continue;
                }

                String optionsList = String.join(", ", mismatchedOptions);
                String description = "Question " + question.getQuestionNumber() + " has option(s) " + optionsList
                        + " not in " + language + " (appears to be " + believedLanguage + "): " + reason;
                errors.add(DetectedQcError.forQuestion(question.getQuestionNumber(), question.getId(), language,
                        "OPTION_LANGUAGE_MISMATCH", description, language, believedLanguage));
            }
        }
        return errors;
    }

    private String firstPassSystemPrompt(String language) {
        return """
                You are checking exam questions recorded as being written in %s. For each question,
                every option (A, B, C, D...) must be written in the SAME language as the question stem
                itself — %s.

                Report a question only when one or more options are clearly written in a DIFFERENT
                language than the rest of that question, not merely containing an occasional embedded
                technical term, proper noun, unit, or formula in another script — that is normal and
                should NOT be reported. Only report a genuine, whole-option language mismatch.

                Never invent a question key or option letter that is not in the input below. If
                every question is internally language-consistent, report an empty list. %s Output
                strictly follows the given JSON schema.
                """.formatted(language == null ? "an unspecified language" : language,
                language == null ? "that same language" : language,
                QcPromptFormatting.QUESTION_KEY_INSTRUCTION);
    }

    private Map<String, Object> firstPassSchema() {
        Map<String, Object> finding = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "questionKey", Map.of("type", "STRING"),
                        "mismatchedOptions", Map.of("type", "ARRAY", "items", Map.of("type", "STRING")),
                        "believedLanguage", Map.of("type", "STRING"),
                        "reason", Map.of("type", "STRING")
                ),
                "required", List.of("questionKey", "mismatchedOptions", "believedLanguage", "reason")
        );
        return Map.of(
                "type", "OBJECT",
                "properties", Map.of("findings", Map.of("type", "ARRAY", "items", finding)),
                "required", List.of("findings")
        );
    }

    private String secondPassSystemPrompt(String language) {
        return """
                You are re-checking a single exam question (recorded as being written in %s) that an
                earlier pass flagged as having one or more options in a different language than the
                rest of the question.

                Confirm true only if an option is genuinely, wholly written in a different language —
                not just containing an embedded technical term, proper noun, unit, or formula in
                another script. Confirm false otherwise. Explain your reasoning briefly. Output
                strictly follows the given JSON schema.
                """.formatted(language == null ? "an unspecified language" : language);
    }

    private String secondPassUserText(ExtractedQuestion question) {
        StringBuilder sb = new StringBuilder();
        sb.append("Question ").append(question.getQuestionNumber()).append(": ").append(question.getQuestion());
        List<String> options = question.getOptions();
        for (int i = 0; i < options.size(); i++) {
            sb.append('\n').append(QcPromptFormatting.optionLabel(i)).append(") ").append(options.get(i));
        }
        return sb.toString();
    }
}
