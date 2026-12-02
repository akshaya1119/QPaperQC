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
 * Error Rule Master catalog entry "Derogatory or Abusive content" — flags a question or option
 * whose text insults, demeans, mocks, or expresses contempt toward a person, group, gender,
 * religion, caste, community, or nationality. LLM-based, checked independently per language, with
 * the same per-candidate second-pass re-check as Duplicate Question/Subject Match — given the
 * reputational stakes of getting this one wrong in either direction, the extra verification step
 * is worth it even though it costs an additional call per candidate.
 *
 * <p>Deliberately narrow: content that merely discusses a difficult or sensitive topic factually
 * (history involving violence or discrimination, diseases, crime, war) is NOT derogatory — only
 * content that is itself insulting or demeaning, or uses slurs/hate speech, qualifies. Both passes
 * restate this distinction explicitly to avoid false positives on legitimate academic content.
 */
@Component
public class DerogatoryContentProcessor implements QcRuleProcessor {

    private final GeminiQcClient geminiQcClient;
    private final QcSecondPassVerifier secondPassVerifier;

    public DerogatoryContentProcessor(GeminiQcClient geminiQcClient, QcSecondPassVerifier secondPassVerifier) {
        this.geminiQcClient = geminiQcClient;
        this.secondPassVerifier = secondPassVerifier;
    }

    @Override
    public String ruleName() {
        return "Derogatory or Abusive content";
    }

    @Override
    public String explanation() {
        return """
                Flags a question or option that insults, demeans or mocks a person, group, gender, religion, caste, community or nationality. Merely mentioning a sensitive topic is not flagged.
                Each finding is re-checked before it is reported. Uses AI.""";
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
                    "Analyzing " + language + " (" + group.size() + " questions) for derogatory or abusive content…");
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

                String offendingText = candidateNode.path("offendingText").asString("");
                String reason = candidateNode.path("reason").asString("");

                context.progressStore().phase(context.runId(), "Verifying candidate " + (i + 1) + " of "
                        + candidateNodes.size() + ": Q" + question.getQuestionNumber() + "…");

                Map<String, Object> candidate = new LinkedHashMap<>();
                candidate.put("language", language);
                candidate.put("questionNumber", question.getQuestionNumber());
                candidate.put("offendingText", offendingText);
                candidate.put("reason", reason);

                boolean confirmed = secondPassVerifier.confirm(context, ruleName(), candidate,
                        secondPassSystemPrompt(language), secondPassUserText(question, offendingText));
                if (!confirmed) {
                    continue;
                }

                String description = "Question " + question.getQuestionNumber()
                        + " contains derogatory or abusive content ('" + offendingText + "'): " + reason;
                errors.add(DetectedQcError.forQuestion(question.getQuestionNumber(), question.getId(), language,
                        "DEROGATORY_CONTENT", description, null, offendingText));
            }
        }
        return errors;
    }

    private String firstPassSystemPrompt(String language) {
        return """
                You are checking exam questions (written in %s) for derogatory, abusive,
                discriminatory, or offensive content — text that insults, demeans, mocks, or
                expresses contempt toward a person, group, gender, religion, caste, community, or
                nationality.

                Do NOT flag content that merely discusses a difficult or sensitive topic factually
                or academically (e.g. history involving violence or discrimination, diseases,
                crime, war) — only flag content that is itself insulting, demeaning, or uses slurs
                or hate speech, never content that describes such things neutrally.

                Report a finding only when you are genuinely confident the text is derogatory or
                abusive, not merely difficult, sensitive, or unpleasant in subject matter. Consider
                both the question text and all of its options — set offendingText to the exact
                question or option text that triggered the finding. Never invent a question key
                that is not in the input below. If nothing qualifies, report an empty list. %s
                Output strictly follows the given JSON schema.
                """.formatted(language == null ? "an unspecified language" : language,
                QcPromptFormatting.QUESTION_KEY_INSTRUCTION);
    }

    private Map<String, Object> firstPassSchema() {
        Map<String, Object> finding = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "questionKey", Map.of("type", "STRING"),
                        "offendingText", Map.of("type", "STRING"),
                        "reason", Map.of("type", "STRING")
                ),
                "required", List.of("questionKey", "offendingText", "reason")
        );
        return Map.of(
                "type", "OBJECT",
                "properties", Map.of("findings", Map.of("type", "ARRAY", "items", finding)),
                "required", List.of("findings")
        );
    }

    private String secondPassSystemPrompt(String language) {
        return """
                You are re-checking a single exam question (written in %s) that an earlier pass
                flagged as possibly containing derogatory or abusive content.

                Confirm true only if the flagged text is genuinely insulting, demeaning, or uses
                slurs or hate speech toward a person, group, gender, religion, caste, community, or
                nationality. Confirm false if it merely discusses a difficult or sensitive topic
                factually or academically, even if unpleasant in subject matter. Explain your
                reasoning briefly. Output strictly follows the given JSON schema.
                """.formatted(language == null ? "an unspecified language" : language);
    }

    private String secondPassUserText(ExtractedQuestion question, String offendingText) {
        StringBuilder sb = new StringBuilder();
        sb.append("Flagged text: ").append(offendingText);
        sb.append("\n\nQuestion ").append(question.getQuestionNumber()).append(": ").append(question.getQuestion());
        List<String> options = question.getOptions();
        for (int i = 0; i < options.size(); i++) {
            sb.append('\n').append(QcPromptFormatting.optionLabel(i)).append(") ").append(options.get(i));
        }
        return sb.toString();
    }
}
