package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Error Rule Master catalog entry "All question must be in same language" — every question
 * recorded under a given language must actually BE written in that language. Checked
 * independently per language on a bilingual paper (the "left half must all be English" case);
 * for a monolingual submission there's only one group, checked against the Paper Language
 * selected at Receiving Manuscript.
 *
 * <p>This catches a failure mode extraction itself can't: for a MONOLINGUAL submission, the
 * extraction prompt is TOLD which language to assume (see ExtractionPromptBuilder) rather than
 * judging it independently — so if the Administrator selected the wrong Paper Language at
 * Receiving Manuscript, every question silently inherits that wrong label with nothing to catch
 * it until now. A BILINGUAL paper's per-column language IS judged independently at extraction
 * time, so a mismatch there is more likely a genuine extraction slip.
 *
 * <p>LLM-based for the same reason as "All Option in same Language" — see
 * that class's javadoc on the deterministic-script-check alternative considered and not taken.
 */
@Component
public class AllQuestionsSameLanguageProcessor implements QcRuleProcessor {

    private final GeminiQcClient geminiQcClient;
    private final QcSecondPassVerifier secondPassVerifier;

    public AllQuestionsSameLanguageProcessor(GeminiQcClient geminiQcClient, QcSecondPassVerifier secondPassVerifier) {
        this.geminiQcClient = geminiQcClient;
        this.secondPassVerifier = secondPassVerifier;
    }

    @Override
    public String ruleName() {
        return "All question must be in same language";
    }

    @Override
    public String explanation() {
        return """
                Checks that every question recorded under a language is really written in that language — e.g. the Hindi column contains no English questions, or a paper received as "Hindi Only" really is in Hindi.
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
            String expectedLanguage = entry.getKey();
            List<ExtractedQuestion> group = entry.getValue();
            if (group.isEmpty()) {
                continue;
            }
            context.markLanguageChecked(expectedLanguage);

            QcQuestionKeys keys = QcQuestionKeys.of(group);

            context.progressStore().phase(context.runId(),
                    "Analyzing " + expectedLanguage + " (" + group.size() + " questions) for language consistency…");
            String userText = QcPromptFormatting.formatQuestionsOnly(group, keys);
            JsonNode result = geminiQcClient.call(firstPassSystemPrompt(expectedLanguage), userText, firstPassSchema());

            List<JsonNode> candidateNodes = new ArrayList<>();
            result.path("findings").forEach(candidateNodes::add);

            for (int i = 0; i < candidateNodes.size(); i++) {
                JsonNode candidateNode = candidateNodes.get(i);
                ExtractedQuestion question = keys.find(candidateNode.path("questionKey").asString(null));
                if (question == null) {
                    continue;
                }

                String believedLanguage = candidateNode.path("believedLanguage").asString("");
                String reason = candidateNode.path("reason").asString("");

                context.progressStore().phase(context.runId(), "Verifying candidate " + (i + 1) + " of "
                        + candidateNodes.size() + ": Q" + question.getQuestionNumber() + "…");

                Map<String, Object> candidate = new LinkedHashMap<>();
                candidate.put("expectedLanguage", expectedLanguage);
                candidate.put("questionNumber", question.getQuestionNumber());
                candidate.put("believedLanguage", believedLanguage);
                candidate.put("reason", reason);

                boolean confirmed = secondPassVerifier.confirm(context, ruleName(), candidate,
                        secondPassSystemPrompt(expectedLanguage), secondPassUserText(question));
                if (!confirmed) {
                    continue;
                }

                String description = "Question " + question.getQuestionNumber() + " is recorded as " + expectedLanguage
                        + " (per the Paper Language selected at Receiving Manuscript: " + context.manuscriptLanguage()
                        + ") but appears to be written in " + believedLanguage + ": " + reason;
                errors.add(DetectedQcError.forQuestion(question.getQuestionNumber(), question.getId(), expectedLanguage,
                        "QUESTION_LANGUAGE_MISMATCH", description, expectedLanguage, believedLanguage));
            }
        }
        return errors;
    }

    private String firstPassSystemPrompt(String expectedLanguage) {
        return """
                You are checking whether exam questions recorded as being written in %s are actually
                written in that language.

                Report a question only when its text is clearly, predominantly written in a DIFFERENT
                language — not merely containing an occasional embedded technical term, proper noun,
                unit, or formula in another script, which is normal and should NOT be reported.

                Never invent a question key that is not in the input below. If every question is
                genuinely in %s, report an empty list. %s Output strictly follows the given JSON
                schema.
                """.formatted(expectedLanguage == null ? "an unspecified language" : expectedLanguage,
                expectedLanguage == null ? "the same language" : expectedLanguage,
                QcPromptFormatting.QUESTION_KEY_INSTRUCTION);
    }

    private Map<String, Object> firstPassSchema() {
        Map<String, Object> finding = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "questionKey", Map.of("type", "STRING"),
                        "believedLanguage", Map.of("type", "STRING"),
                        "reason", Map.of("type", "STRING")
                ),
                "required", List.of("questionKey", "believedLanguage", "reason")
        );
        return Map.of(
                "type", "OBJECT",
                "properties", Map.of("findings", Map.of("type", "ARRAY", "items", finding)),
                "required", List.of("findings")
        );
    }

    private String secondPassSystemPrompt(String expectedLanguage) {
        return """
                You are re-checking a single exam question that an earlier pass flagged as possibly not
                being written in its recorded language, %s.

                Confirm true only if the question's text is genuinely, predominantly written in a
                different language — not just containing an embedded technical term, proper noun,
                unit, or formula in another script. Confirm false otherwise. Explain your reasoning
                briefly. Output strictly follows the given JSON schema.
                """.formatted(expectedLanguage == null ? "an unspecified language" : expectedLanguage);
    }

    private String secondPassUserText(ExtractedQuestion question) {
        return "Question " + question.getQuestionNumber() + ": " + question.getQuestion();
    }
}
