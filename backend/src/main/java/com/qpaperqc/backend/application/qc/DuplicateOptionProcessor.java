package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Error Rule Master catalog entry "Duplicate Option" — split out from "Duplicate question" so an
 * operator can run either check independently: two or more options within the SAME question that
 * mean the same thing. LLM-based per the user's decision (same as Duplicate Question), with the
 * same per-candidate second-pass re-check before persisting.
 *
 * <p>A LITERAL, character-for-character duplicate (two options with the exact same text) doesn't
 * need an LLM's judgment at all — and relying on one for it was exactly the problem: a large
 * batched call over many questions can miss an obvious pair on one run and catch it on the next
 * (temperature 0.0 reduces but does not eliminate run-to-run variance), which is what "it caught
 * it last time but not this time" was. {@link #findExactDuplicates} checks every question
 * deterministically first, with zero API cost and zero variance; the LLM pass still runs
 * afterward to catch same-MEANING-different-wording duplicates, which genuinely need judgment,
 * skipping any pair the deterministic check already found.
 */
@Component
public class DuplicateOptionProcessor implements QcRuleProcessor {

    private final GeminiQcClient geminiQcClient;
    private final QcSecondPassVerifier secondPassVerifier;

    public DuplicateOptionProcessor(GeminiQcClient geminiQcClient, QcSecondPassVerifier secondPassVerifier) {
        this.geminiQcClient = geminiQcClient;
        this.secondPassVerifier = secondPassVerifier;
    }

    @Override
    public String ruleName() {
        return "Duplicate Option";
    }

    @Override
    public String explanation() {
        return """
                Flags two or more options in the same question that mean the same thing.
                Exact copies are caught without AI; options saying the same thing in different words are found by AI and re-checked before they are reported.""";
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

            // Deterministic pass first — catches literal duplicates with zero API cost and zero
            // run-to-run variance, and tells the LLM pass which pairs to skip re-flagging.
            Set<String> alreadyFound = new HashSet<>();
            for (ExtractedQuestion question : group) {
                for (int[] pair : findExactDuplicates(question.getOptions())) {
                    String description = "Duplicate options found in question " + question.getQuestionNumber() + ": "
                            + QcPromptFormatting.optionLabel(pair[0]) + " and " + QcPromptFormatting.optionLabel(pair[1])
                            + " — both options have identical text.";
                    errors.add(new DetectedQcError(question.getQuestionNumber(), question.getId(), null, language,
                            "DUPLICATE_OPTION", null, null, description, null, null));
                    alreadyFound.add(pairKey(question.getId(), pair[0], pair[1]));
                }
            }

            context.progressStore().phase(context.runId(),
                    "Analyzing " + language + " (" + group.size() + " questions) for duplicate options…");
            String userText = QcPromptFormatting.formatWithOptions(group, keys);
            JsonNode result = geminiQcClient.call(firstPassSystemPrompt(language), userText, firstPassSchema());

            List<JsonNode> candidateNodes = new ArrayList<>();
            result.path("duplicates").forEach(candidateNodes::add);

            for (int i = 0; i < candidateNodes.size(); i++) {
                JsonNode candidateNode = candidateNodes.get(i);
                ExtractedQuestion question = keys.find(candidateNode.path("questionKey").asString(null));
                if (question == null) {
                    continue;
                }

                Integer indexA = optionIndex(candidateNode.path("optionA").asString(null));
                Integer indexB = optionIndex(candidateNode.path("optionB").asString(null));
                List<String> options = question.getOptions();
                if (indexA == null || indexB == null || indexA.equals(indexB)
                        || indexA >= options.size() || indexB >= options.size()
                        || alreadyFound.contains(pairKey(question.getId(), indexA, indexB))) {
                    continue;
                }

                context.progressStore().phase(context.runId(), "Verifying candidate " + (i + 1) + " of "
                        + candidateNodes.size() + ": Q" + question.getQuestionNumber() + " (" + QcPromptFormatting.optionLabel(indexA)
                        + " vs " + QcPromptFormatting.optionLabel(indexB) + ")…");

                Map<String, Object> candidate = new LinkedHashMap<>();
                candidate.put("language", language);
                candidate.put("questionNumber", question.getQuestionNumber());
                candidate.put("optionA", candidateNode.path("optionA").asString(""));
                candidate.put("optionB", candidateNode.path("optionB").asString(""));
                candidate.put("reason", candidateNode.path("reason").asString(""));

                boolean confirmed = secondPassVerifier.confirm(context, ruleName(), candidate,
                        secondPassSystemPrompt(language), secondPassUserText(question, indexA, indexB));
                if (!confirmed) {
                    continue;
                }

                String description = "Duplicate options found in question " + question.getQuestionNumber() + ": "
                        + QcPromptFormatting.optionLabel(indexA) + " and " + QcPromptFormatting.optionLabel(indexB)
                        + " — " + candidate.get("reason");
                errors.add(new DetectedQcError(question.getQuestionNumber(), question.getId(), null, language,
                        "DUPLICATE_OPTION", null, null, description, null, null));
                alreadyFound.add(pairKey(question.getId(), indexA, indexB));
            }
        }
        return errors;
    }

    /** Every pair of options with identical (trimmed) text — a literal duplicate needs no
     * semantic judgment, just string equality. */
    private List<int[]> findExactDuplicates(List<String> options) {
        List<int[]> pairs = new ArrayList<>();
        for (int i = 0; i < options.size(); i++) {
            String a = options.get(i) == null ? "" : options.get(i).trim();
            if (a.isEmpty()) {
                continue;
            }
            for (int j = i + 1; j < options.size(); j++) {
                String b = options.get(j) == null ? "" : options.get(j).trim();
                if (a.equals(b)) {
                    pairs.add(new int[] {i, j});
                }
            }
        }
        return pairs;
    }

    private String pairKey(java.util.UUID questionId, int indexA, int indexB) {
        int lo = Math.min(indexA, indexB);
        int hi = Math.max(indexA, indexB);
        return questionId + ":" + lo + ":" + hi;
    }

    private Integer optionIndex(String label) {
        if (label == null || label.isBlank()) {
            return null;
        }
        char letter = Character.toUpperCase(label.trim().charAt(0));
        if (letter < 'A' || letter > 'Z') {
            return null;
        }
        return letter - 'A';
    }

    private String firstPassSystemPrompt(String language) {
        return """
                You are checking exam questions written in %s for duplicate options — two or more
                options WITHIN THE SAME question that mean the same thing, ignoring minor differences in
                wording or formatting.

                Report a pair only when you are genuinely confident they are duplicates. Do not report
                options that are merely similar or related but distinguishable answers. Never invent a
                question number or option letter that is not in the input below. If there are no
                duplicate options anywhere, report an empty list. %s Output strictly follows the given
                JSON schema.
                """.formatted(language == null ? "an unspecified language" : language,
                QcPromptFormatting.QUESTION_KEY_INSTRUCTION);
    }

    private Map<String, Object> firstPassSchema() {
        Map<String, Object> duplicate = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "questionKey", Map.of("type", "STRING"),
                        "optionA", Map.of("type", "STRING"),
                        "optionB", Map.of("type", "STRING"),
                        "reason", Map.of("type", "STRING")
                ),
                "required", List.of("questionKey", "optionA", "optionB", "reason")
        );
        return Map.of(
                "type", "OBJECT",
                "properties", Map.of("duplicates", Map.of("type", "ARRAY", "items", duplicate)),
                "required", List.of("duplicates")
        );
    }

    private String secondPassSystemPrompt(String language) {
        return """
                You are re-checking a single candidate pair of options (from one exam question, written
                in %s) that an earlier pass flagged as possible duplicates. Confirm true only if they
                genuinely mean the same thing. Confirm false if they are distinguishable answers, even if
                similar. Explain your reasoning briefly. Output strictly follows the given JSON schema.
                """.formatted(language == null ? "an unspecified language" : language);
    }

    private String secondPassUserText(ExtractedQuestion question, int indexA, int indexB) {
        List<String> options = question.getOptions();
        return "Question " + question.getQuestionNumber() + ": " + question.getQuestion()
                + "\n\nOption " + QcPromptFormatting.optionLabel(indexA) + ": " + options.get(indexA)
                + "\nOption " + QcPromptFormatting.optionLabel(indexB) + ": " + options.get(indexB);
    }
}
