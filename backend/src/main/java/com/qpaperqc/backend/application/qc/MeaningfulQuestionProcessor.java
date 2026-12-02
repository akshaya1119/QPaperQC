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
 * Error Rule Master catalog entry "Meaningful Question" — flags a question that is not logically
 * or factually coherent (e.g. comparing physical quantities of incompatible dimensions, an
 * internally contradictory setup, a nonsensical premise), checked independently per language.
 * LLM-based, with the same per-candidate second-pass re-check as Derogatory Content/Relevant
 * Questions, since "is this meaningful" is a subjective judgment with real false-positive risk.
 *
 * <p>Unlike Relevant Questions, this does not require an assigned Subject to run — a question can
 * be incoherent regardless of subject classification. When a Subject is assigned it's included as
 * context (the same physics-dimensional-mismatch style of error is easier to judge with subject
 * context than without), but its absence is not a reason to skip the check.
 *
 * <p>Reports the problem only, never a replacement (the AI must not invent content): it once
 * proposed unrelated songs for a garbled lyrics question (5017.pdf Q68), one click away from being
 * accepted into the paper.
 */
@Component
public class MeaningfulQuestionProcessor implements QcRuleProcessor {

    private final GeminiQcClient geminiQcClient;
    private final QcSecondPassVerifier secondPassVerifier;

    private final QcGroupContent groupContent;

    public MeaningfulQuestionProcessor(GeminiQcClient geminiQcClient, QcSecondPassVerifier secondPassVerifier,
                                       QcGroupContent groupContent) {
        this.geminiQcClient = geminiQcClient;
        this.secondPassVerifier = secondPassVerifier;
        this.groupContent = groupContent;
    }

    @Override
    public String ruleName() {
        return "Meaningful Question";
    }

    @Override
    public String explanation() {
        return """
                Flags a question that makes no logical sense — e.g. it compares quantities that can't be compared, contradicts itself, or has no possible answer. Reports the problem only, never a replacement question.
                Passage and figure questions are judged together with their passage or figure. Formatting lost in transcription (underlining, bars over digits) is never treated as a fault.
                Each finding is re-checked before it is reported. Uses AI.""";
    }

    @Override
    public boolean requiresParameter() {
        return false;
    }

    @Override
    public List<DetectedQcError> process(List<ExtractedQuestion> questions, Integer parameter, QcProcessingContext context, boolean visualVerification) {
        List<DetectedQcError> errors = new ArrayList<>();
        String assignedSubject = context.subjectName();

        QcGroupContent.Session sharedContent = groupContent.open(context);

        for (Map.Entry<String, List<ExtractedQuestion>> entry : QcQuestionGrouping.groupByLanguage(questions).entrySet()) {
            String language = entry.getKey();
            List<ExtractedQuestion> all = entry.getValue();
            if (all.isEmpty()) {
                continue;
            }
            context.markLanguageChecked(language);

            // A question based on a passage / shared figure ("…in the above passage…") only makes
            // sense with it — so each group is judged with its passage or figure in front of the
            // model, in both passes. A group with nothing usable falls back to the plain check.
            List<ExtractedQuestion> standalone = new ArrayList<>(QcGroupContent.standalone(all));
            for (Map.Entry<Integer, List<ExtractedQuestion>> grouped : QcGroupContent.byGroup(all).entrySet()) {
                QcGroupContent.Shared shared = sharedContent.resolve(grouped.getKey(), language, grouped.getValue());
                if (shared == null) {
                    standalone.addAll(grouped.getValue());
                } else {
                    errors.addAll(checkBatch(grouped.getValue(), language, assignedSubject, context, shared));
                }
            }
            if (!standalone.isEmpty()) {
                errors.addAll(checkBatch(standalone, language, assignedSubject, context, null));
            }
        }
        return errors;
    }

    /** One first-pass call over {@code batch}, then a second-pass re-check of each candidate —
     * with the group's shared passage / figure in both when {@code shared} is given. */
    private List<DetectedQcError> checkBatch(List<ExtractedQuestion> batch, String language, String assignedSubject,
                                             QcProcessingContext context, QcGroupContent.Shared shared) {
        List<DetectedQcError> errors = new ArrayList<>();
        QcQuestionKeys keys = QcQuestionKeys.of(batch);

        context.progressStore().phase(context.runId(), "Analyzing " + language
                + (shared != null ? " " + shared.label() : " (" + batch.size() + " questions)") + " for meaningfulness…");
        String prompt = firstPassSystemPrompt(language, assignedSubject) + sharedNote(shared);
        String userText = (shared != null ? shared.promptBlock() + "\n" : "") + QcPromptFormatting.formatWithOptions(batch, keys);
        JsonNode result = call(prompt, userText, shared);

        List<JsonNode> candidateNodes = new ArrayList<>();
        result.path("findings").forEach(candidateNodes::add);

        for (int i = 0; i < candidateNodes.size(); i++) {
            JsonNode candidateNode = candidateNodes.get(i);
            ExtractedQuestion question = keys.find(candidateNode.path("questionKey").asString(null));
            if (question == null) {
                continue;
            }

            String issue = candidateNode.path("issue").asString("");

            context.progressStore().phase(context.runId(), "Verifying candidate " + (i + 1) + " of "
                    + candidateNodes.size() + ": Q" + question.getQuestionNumber() + "…");

            Map<String, Object> candidate = new LinkedHashMap<>();
            candidate.put("language", language);
            candidate.put("questionNumber", question.getQuestionNumber());
            candidate.put("issue", issue);
            if (shared != null) {
                candidate.put("judgedAgainst", shared.label());
            }

            boolean confirmed = secondPassVerifier.confirm(context, ruleName(), candidate,
                    secondPassSystemPrompt(language, assignedSubject) + sharedNote(shared),
                    (shared != null ? shared.promptBlock() + "\n" : "") + secondPassUserText(question),
                    shared != null ? shared.attachment() : null);
            if (!confirmed) {
                continue;
            }

            String description = "Question " + question.getQuestionNumber() + " does not appear to be a meaningful "
                    + "question: " + issue;
            errors.add(new DetectedQcError(question.getQuestionNumber(), question.getId(), null, language,
                    "NOT_MEANINGFUL", "Question: " + question.getQuestion(),
                    null, description, null, null));
        }
        return errors;
    }

    private JsonNode call(String prompt, String userText, QcGroupContent.Shared shared) {
        if (shared == null || shared.attachment() == null) {
            return geminiQcClient.call(prompt, userText, firstPassSchema());
        }
        return shared.attachment().isPdf()
                ? geminiQcClient.callWithPdf(prompt, userText, shared.attachment().bytes(), firstPassSchema())
                : geminiQcClient.callWithImage(prompt, userText, shared.attachment().bytes(), firstPassSchema());
    }

    /** Added to both passes' prompts when the questions belong to a passage / figure group. */
    private static String sharedNote(QcGroupContent.Shared shared) {
        if (shared == null) {
            return "";
        }
        String what = shared.isPassage() ? "passage given at the top of the input" : "figure described at the top of the input (attached)";
        return """

                These questions all belong to one group based on the shared %s. A question that
                refers to "the passage", "the poem", "the above lines", "the figure" or similar is
                referring to THAT shared content — it is provided, so never report a question as
                referring to a missing passage or figure. Judge each question's meaning with that
                shared content in mind.
                """.formatted(what);
    }

    private String firstPassSystemPrompt(String language, String assignedSubject) {
        return """
                You are checking exam questions (written in %s) for whether each one is a meaningful,
                logically and factually coherent question%s.

                A question is NOT meaningful when it does something like: compares or equates two
                quantities of incompatible dimensions or kinds (e.g. asking whether a velocity of
                3 m/second is greater than an acceleration of 5 m/sec² — velocity and acceleration
                are not comparable at all), is internally self-contradictory, describes an
                impossible or nonsensical scenario, or asks something with no coherent answer given
                its own premise. This is about logical/factual coherence of the question itself —
                not grammar, not whether it's hard, not whether you personally find it well-written.

                Report a finding only when you are genuinely confident the question is incoherent in
                this way, not merely unusual, difficult, or oddly phrased. Consider the question text
                and its options together. Never invent a question key that is not in the input
                below. If every question is meaningful, report an empty list.

                Only describe what is wrong — never propose a replacement question, replacement
                wording or any new content: a person fixes the question against the scanned paper.
                If the text looks garbled (letters or words that make no sense, as when handwriting
                was misread), say "Unreadable — check against scan" and do not guess what it was
                meant to say. %s Output strictly follows the given JSON schema.
                """.formatted(
                language == null ? "an unspecified language" : language,
                (assignedSubject == null || assignedSubject.isBlank()) ? "" : " for the subject \"" + assignedSubject + "\"",
                QcPromptFormatting.QUESTION_KEY_INSTRUCTION);
    }

    private Map<String, Object> firstPassSchema() {
        Map<String, Object> finding = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "questionKey", Map.of("type", "STRING"),
                        "issue", Map.of("type", "STRING")
                ),
                "required", List.of("questionKey", "issue")
        );
        return Map.of(
                "type", "OBJECT",
                "properties", Map.of("findings", Map.of("type", "ARRAY", "items", finding)),
                "required", List.of("findings")
        );
    }

    private String secondPassSystemPrompt(String language, String assignedSubject) {
        return """
                You are re-checking a single exam question (written in %s) that an earlier pass
                flagged as possibly not meaningful — not logically or factually coherent%s.

                Confirm true only if the question genuinely does not make coherent sense (e.g.
                compares incompatible quantities, is self-contradictory, or has no sensible answer
                given its own premise). Confirm false if it is a valid question, even if unusually
                phrased or difficult. %s Explain your reasoning briefly. Output strictly follows the
                given JSON schema.
                """.formatted(
                language == null ? "an unspecified language" : language,
                (assignedSubject == null || assignedSubject.isBlank()) ? "" : " for the subject \"" + assignedSubject + "\"",
                QcPromptFormatting.FORMATTING_NOTE);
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
