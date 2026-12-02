package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.application.SubjectRules;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Error Rule Master catalog entry "Relevant Questions" (originally shipped as "Questions from
 * subject") — flags a question whose actual topic doesn't belong to the manuscript's assigned
 * Subject (Subject Master + Receiving Manuscript dropdown), checked independently per language.
 * LLM-based per the user's decision, with the same per-candidate second-pass re-check before
 * persisting (confirmed ON, same as Duplicate Question).
 *
 * <p>A question in a passage / shared-figure group is NOT judged against the subject: it is judged
 * against its own passage or figure (a reading-comprehension question about advertising is fine in
 * a Hindi paper). Both passes see that passage or figure — see {@link QcGroupContent}.
 */
@Component
public class SubjectMatchProcessor implements QcRuleProcessor {

    private final GeminiQcClient geminiQcClient;
    private final QcSecondPassVerifier secondPassVerifier;
    private final QcGroupContent groupContent;

    public SubjectMatchProcessor(GeminiQcClient geminiQcClient, QcSecondPassVerifier secondPassVerifier,
                                 QcGroupContent groupContent) {
        this.geminiQcClient = geminiQcClient;
        this.secondPassVerifier = secondPassVerifier;
        this.groupContent = groupContent;
    }

    /** Subject Master name meaning "this paper spans several subjects" — there is no single
     * subject to judge relevance against, so this rule doesn't apply (the Error Processing screen
     * greys it out, and ManuscriptQcService refuses it). Matched case-insensitively. */
    public static final String RULE_NAME = "Relevant Questions";

    public static boolean appliesToSubject(String subjectName) {
        return !SubjectRules.isMultiple(subjectName);
    }

    @Override
    public String ruleName() {
        return RULE_NAME;
    }

    @Override
    public String explanation() {
        return """
                Flags a question whose topic doesn't belong to the manuscript's Subject. Passage and figure questions are judged against their own passage or figure instead of the Subject.
                Not available when the Subject is "Multiple". Each finding is re-checked before it is reported. Uses AI.""";
    }

    @Override
    public boolean requiresParameter() {
        return false;
    }

    @Override
    public List<DetectedQcError> process(List<ExtractedQuestion> questions, Integer parameter, QcProcessingContext context, boolean visualVerification) {
        List<DetectedQcError> errors = new ArrayList<>();
        String assignedSubject = context.subjectName();
        boolean hasSubject = assignedSubject != null && !assignedSubject.isBlank();
        QcGroupContent.Session shared = groupContent.open(context);

        for (Map.Entry<String, List<ExtractedQuestion>> entry : QcQuestionGrouping.groupByLanguage(questions).entrySet()) {
            String language = entry.getKey();
            List<ExtractedQuestion> all = entry.getValue();
            if (all.isEmpty()) {
                continue;
            }

            // Grouped questions are judged against their passage / figure; any group with nothing
            // usable to judge against falls back to the subject check like a standalone question.
            List<ExtractedQuestion> againstSubject = new ArrayList<>(QcGroupContent.standalone(all));
            for (Map.Entry<Integer, List<ExtractedQuestion>> grouped : QcGroupContent.byGroup(all).entrySet()) {
                QcGroupContent.Shared content = shared.resolve(grouped.getKey(), language, grouped.getValue());
                if (content == null) {
                    againstSubject.addAll(grouped.getValue());
                    continue;
                }
                context.markLanguageChecked(language);
                errors.addAll(checkAgainstShared(grouped.getValue(), content, language, context));
            }

            if (!hasSubject || againstSubject.isEmpty()) {
                continue; // no assigned subject to check standalone questions against
            }
            context.markLanguageChecked(language);
            List<ExtractedQuestion> group = againstSubject;

            QcQuestionKeys keys = QcQuestionKeys.of(group);

            context.progressStore().phase(context.runId(),
                    "Analyzing " + language + " (" + group.size() + " questions) against subject \"" + assignedSubject + "\"…");
            String userText = "Assigned subject: " + assignedSubject + "\n\n" + QcPromptFormatting.formatQuestionsOnly(group, keys);
            JsonNode result = geminiQcClient.call(firstPassSystemPrompt(language), userText, firstPassSchema());

            List<JsonNode> candidateNodes = new ArrayList<>();
            result.path("offTopic").forEach(candidateNodes::add);
            List<DetectedQcError> offSubject = new ArrayList<>();

            for (int i = 0; i < candidateNodes.size(); i++) {
                JsonNode candidateNode = candidateNodes.get(i);
                ExtractedQuestion question = keys.find(candidateNode.path("questionKey").asString(null));
                if (question == null) {
                    continue;
                }

                context.progressStore().phase(context.runId(), "Verifying candidate " + (i + 1) + " of "
                        + candidateNodes.size() + ": Q" + question.getQuestionNumber() + "…");

                String believedSubject = candidateNode.path("believedSubject").asString("");
                Map<String, Object> candidate = new LinkedHashMap<>();
                candidate.put("language", language);
                candidate.put("questionNumber", question.getQuestionNumber());
                candidate.put("assignedSubject", assignedSubject);
                candidate.put("believedSubject", believedSubject);
                candidate.put("reason", candidateNode.path("reason").asString(""));

                boolean confirmed = secondPassVerifier.confirm(context, ruleName(), candidate,
                        secondPassSystemPrompt(language, assignedSubject), secondPassUserText(question, assignedSubject));
                if (!confirmed) {
                    continue;
                }

                String description = "Question " + question.getQuestionNumber()
                        + " does not appear to belong to the assigned subject (" + assignedSubject + ") — appears to be "
                        + believedSubject + ": " + candidate.get("reason");
                offSubject.add(new DetectedQcError(question.getQuestionNumber(), question.getId(), null, language,
                        "OFF_SUBJECT", null, believedSubject.isBlank() ? null : believedSubject, description,
                        assignedSubject, believedSubject.isBlank() ? null : believedSubject));
            }
            errors.addAll(mostOffSubject(offSubject, group.size())
                    ? List.of(subjectMismatch(offSubject, group.size(), language, assignedSubject))
                    : offSubject);
        }
        return errors;
    }

    /**
     * When most of the paper looks like another subject, the subject chosen at Receiving Manuscript is
     * probably wrong (6016.pdf: a Geography paper received as "Hindi" got 93 question errors, all
     * dismissed one by one). Then one paper-level error replaces them, for a person to judge.
     */
    static boolean mostOffSubject(List<DetectedQcError> offSubject, int checked) {
        return offSubject.size() >= 5 && offSubject.size() * 2 >= checked;
    }

    static DetectedQcError subjectMismatch(List<DetectedQcError> offSubject, int checked, String language,
                                           String assignedSubject) {
        String believed = offSubject.stream()
                .map(DetectedQcError::actualValue)
                .filter(v -> v != null && !v.isBlank())
                .collect(java.util.stream.Collectors.groupingBy(v -> v, java.util.stream.Collectors.counting()))
                .entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse("another subject");
        String numbers = offSubject.stream().map(DetectedQcError::questionNumber).limit(20)
                .map(n -> "Q" + n).collect(java.util.stream.Collectors.joining(", "))
                + (offSubject.size() > 20 ? ", …" : "");
        String description = offSubject.size() + " of " + checked + " " + language + " questions look like "
                + believed + ", not the assigned subject (" + assignedSubject + "). Check the subject on the paper: if it is "
                + "wrong, change it in Paper QC (Change subject) and run the \"" + RULE_NAME + "\" rule again. "
                + "Questions: " + numbers;
        return DetectedQcError.documentLevel(language, "SUBJECT_MISMATCH", description, assignedSubject, believed);
    }

    /** Relevance of a group's questions to their own passage / figure — both passes see it. */
    private List<DetectedQcError> checkAgainstShared(List<ExtractedQuestion> members, QcGroupContent.Shared content,
                                                     String language, QcProcessingContext context) {
        List<DetectedQcError> errors = new ArrayList<>();
        QcQuestionKeys keys = QcQuestionKeys.of(members);
        context.progressStore().phase(context.runId(),
                "Analyzing " + language + " " + content.label() + " for relevance…");

        String userText = content.promptBlock() + "\n" + QcPromptFormatting.formatQuestionsOnly(members, keys);
        JsonNode result = content.attachment() == null
                ? geminiQcClient.call(sharedFirstPassPrompt(language, content), userText, sharedFirstPassSchema())
                : content.attachment().isPdf()
                        ? geminiQcClient.callWithPdf(sharedFirstPassPrompt(language, content), userText,
                                content.attachment().bytes(), sharedFirstPassSchema())
                        : geminiQcClient.callWithImage(sharedFirstPassPrompt(language, content), userText,
                                content.attachment().bytes(), sharedFirstPassSchema());

        for (JsonNode candidateNode : result.path("notRelated")) {
            ExtractedQuestion question = keys.find(candidateNode.path("questionKey").asString(null));
            if (question == null) {
                continue;
            }
            String reason = candidateNode.path("reason").asString("");
            Map<String, Object> candidate = new LinkedHashMap<>();
            candidate.put("language", language);
            candidate.put("questionNumber", question.getQuestionNumber());
            candidate.put("against", content.label());
            candidate.put("reason", reason);

            String recheckText = content.promptBlock() + "\nQuestion " + question.getQuestionNumber() + ": "
                    + question.getQuestion();
            boolean confirmed = secondPassVerifier.confirm(context, ruleName(), candidate,
                    sharedSecondPassPrompt(language, content), recheckText, content.attachment());
            if (!confirmed) {
                continue;
            }

            String description = "Question " + question.getQuestionNumber() + " does not appear to be based on "
                    + content.label() + " it is grouped with: " + reason;
            errors.add(new DetectedQcError(question.getQuestionNumber(), question.getId(), null, language,
                    content.isPassage() ? "NOT_RELATED_TO_PASSAGE" : "NOT_RELATED_TO_FIGURE",
                    "Question: " + question.getQuestion(), null, description, content.label(), null));
        }
        return errors;
    }

    private String sharedFirstPassPrompt(String language, QcGroupContent.Shared content) {
        String what = content.isPassage() ? "the shared passage given below" : "the shared figure described below";
        return """
                You are checking exam questions (written in %s) that all belong to one group based on
                %s. These questions are meant to be answered from that %s — judge each one against it,
                NOT against the subject of the paper.

                Report a question only when it clearly has nothing to do with the %s — it cannot be
                answered from it and does not refer to it. Questions about its meaning, wording, theme,
                lines, data or details are relevant. If every question relates to it, report an empty
                list. Never invent a question key that is not in the input. %s Output strictly
                follows the given JSON schema.
                """.formatted(language == null ? "an unspecified language" : language, what,
                content.isPassage() ? "passage" : "figure", content.isPassage() ? "passage" : "figure",
                QcPromptFormatting.QUESTION_KEY_INSTRUCTION);
    }

    private Map<String, Object> sharedFirstPassSchema() {
        Map<String, Object> item = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "questionKey", Map.of("type", "STRING"),
                        "reason", Map.of("type", "STRING")
                ),
                "required", List.of("questionKey", "reason")
        );
        return Map.of(
                "type", "OBJECT",
                "properties", Map.of("notRelated", Map.of("type", "ARRAY", "items", item)),
                "required", List.of("notRelated")
        );
    }

    private String sharedSecondPassPrompt(String language, QcGroupContent.Shared content) {
        String what = content.isPassage() ? "passage" : "figure";
        return """
                You are re-checking a single exam question (written in %s) that an earlier pass flagged
                as possibly unrelated to the %s it is grouped with (given below). Judge it against that
                %s only, not against the subject of the paper.

                Confirm true only if the question genuinely cannot be answered from the %s and does
                not refer to it. Confirm false if it relates to it in any reasonable way. Explain your
                reasoning briefly. Output strictly follows the given JSON schema.
                """.formatted(language == null ? "an unspecified language" : language, what, what, what);
    }

    private String firstPassSystemPrompt(String language) {
        return """
                You are checking whether exam questions (written in %s) actually belong to the subject
                they were assigned to, using only ordinary reasoning about the question text below.

                Report a question only when its topic clearly does NOT belong to the assigned subject —
                state which subject you believe it actually belongs to instead. Do not report borderline
                or interdisciplinary questions where the assigned subject is a reasonable classification.
                Never invent a question key that is not in the input below. If every question fits the
                assigned subject, report an empty list. %s Output strictly follows the given JSON schema.
                """.formatted(language == null ? "an unspecified language" : language,
                QcPromptFormatting.QUESTION_KEY_INSTRUCTION);
    }

    private Map<String, Object> firstPassSchema() {
        Map<String, Object> item = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "questionKey", Map.of("type", "STRING"),
                        "believedSubject", Map.of("type", "STRING"),
                        "reason", Map.of("type", "STRING")
                ),
                "required", List.of("questionKey", "believedSubject", "reason")
        );
        return Map.of(
                "type", "OBJECT",
                "properties", Map.of("offTopic", Map.of("type", "ARRAY", "items", item)),
                "required", List.of("offTopic")
        );
    }

    private String secondPassSystemPrompt(String language, String assignedSubject) {
        return """
                You are re-checking a single exam question (written in %s) that an earlier pass flagged
                as possibly not belonging to its assigned subject, "%s".

                Confirm true only if the question's topic genuinely does not fit that subject. Confirm
                false if it is a reasonable fit, even if it also touches another subject. Explain your
                reasoning briefly. Output strictly follows the given JSON schema.
                """.formatted(language == null ? "an unspecified language" : language, assignedSubject);
    }

    private String secondPassUserText(ExtractedQuestion question, String assignedSubject) {
        return "Assigned subject: " + assignedSubject
                + "\n\nQuestion " + question.getQuestionNumber() + ": " + question.getQuestion();
    }
}
