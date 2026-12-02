package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Error Rule Master catalog entry "Grammatical Errors" (renamed from "Grammatical Errors in
 * Question and Options" — same rule, shorter name) — LLM-based
 * (grammar has no deterministic check available), no second-pass verification (per the user's
 * explicit call: leave Grammar and "One of the options is the correct answer" first-pass only).
 * Checked independently per language on a bilingual paper.
 *
 * <p>Deliberately grammar-only: option ordering ("None of these" last etc.) used to be asked here
 * too, but an LLM can't satisfy "must be last" when two such options co-occur and invented its own
 * ordering rules — placement is now solely the deterministic "Pinned Option" rule's job.
 */
@Component
public class GrammarCheckProcessor implements QcRuleProcessor {

    private final GeminiQcClient geminiQcClient;

    public GrammarCheckProcessor(GeminiQcClient geminiQcClient) {
        this.geminiQcClient = geminiQcClient;
    }

    @Override
    public String ruleName() {
        return "Grammatical Errors";
    }

    @Override
    public String explanation() {
        return """
                Checks the spelling, grammar and punctuation of each question and its options — British English for English, each language's own conventions otherwise. Shows the original text and a corrected version.
                Does not judge content, correctness or option order. Uses AI (single pass).""";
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
                    "Analyzing " + language + " (" + group.size() + " question" + (group.size() == 1 ? "" : "s") + ")…");
            String userText = QcPromptFormatting.formatWithOptions(group, keys);
            JsonNode result = geminiQcClient.call(systemPrompt(language), userText, schema());

            for (JsonNode finding : result.path("findings")) {
                ExtractedQuestion question = keys.find(finding.path("questionKey").asString(null));
                if (question == null) {
                    continue; // guards against a hallucinated question key never seen in the input
                }

                String issueType = issueCategory(finding.path("issueType").asString(null));
                String description = finding.path("description").asString(null);
                if (description == null || description.isBlank()) {
                    continue;
                }
                String suggestedCorrection = finding.path("suggestedCorrection").asString(null);
                String originalText = originalText(question,
                        finding.path("target").asString(null), finding.path("optionLabel").asString(null));

                // Unreadable (the AI says so, or its "correction" rewrites the text): no suggested
                // correction — its text is only a labelled guess, in the expected value.
                if (description.strip().startsWith("Unreadable")
                        || QcSuggestionGuard.isRewrite(withoutLabel(originalText), suggestedCorrection)) {
                    String guess = suggestedCorrection == null || suggestedCorrection.isBlank()
                            || suggestedCorrection.strip().equals(withoutLabel(originalText).strip()) ? null : suggestedCorrection.strip();
                    errors.add(new DetectedQcError(
                            question.getQuestionNumber(), question.getId(), null, language,
                            QcSuggestionGuard.UNREADABLE_CATEGORY, originalText, null,
                            QcSuggestionGuard.unreadableDescription(guess), guess, null));
                    continue;
                }

                errors.add(new DetectedQcError(
                        question.getQuestionNumber(), question.getId(), null, language, issueType,
                        originalText, suggestedCorrection, description, null, null));
            }
        }
        return errors;
    }

    /**
     * The original text shown next to the suggestion on every results screen/download, so a
     * reviewer can compare the two. Taken from the stored extraction rather than echoed back by
     * the LLM, so it's exactly what was extracted. An option label that doesn't exist on this
     * question (or a missing/unknown target) falls back to the question text.
     */
    private String originalText(ExtractedQuestion question, String target, String optionLabel) {
        if ("OPTION".equalsIgnoreCase(target) && optionLabel != null) {
            String label = optionLabel.trim().replaceAll("[^A-Za-z]", "").toUpperCase();
            List<String> options = question.getOptions();
            if (label.length() == 1) {
                int index = label.charAt(0) - 'A';
                if (index >= 0 && index < options.size()) {
                    return "Option " + label + ": " + options.get(index);
                }
            }
        }
        return "Question: " + question.getQuestion();
    }

    /** The bare text, without the "Question: " / "Option B: " label {@link #originalText} puts in front. */
    private static String withoutLabel(String originalText) {
        return originalText.replaceFirst("^(Question|Option [A-Z]): ", "");
    }

    /** The categories a grammar finding is saved under (manuscript_qc_errors.category, at most 30 characters). */
    static final List<String> ISSUE_TYPES = List.of("GRAMMAR", "SPELLING", "PUNCTUATION");

    /**
     * The AI's issue type as one of {@link #ISSUE_TYPES}. Anything else (a longer label like
     * "SPELLING_AND_PUNCTUATION_ERROR", a phrase, or nothing) is mapped to the closest one, so an odd
     * answer can never stop the run's errors from being saved (it once failed a whole QC run).
     */
    static String issueCategory(String issueType) {
        String t = issueType == null ? "" : issueType.trim().toUpperCase(java.util.Locale.ROOT);
        if (ISSUE_TYPES.contains(t)) {
            return t;
        }
        if (t.contains("SPELL")) {
            return "SPELLING";
        }
        if (t.contains("PUNCT")) {
            return "PUNCTUATION";
        }
        return "GRAMMAR";
    }

    private String systemPrompt(String language) {
        return """
                You are a strict proofreader reviewing exam questions that were OCR-extracted from a
                handwritten paper written in %s.

                Check ONLY the grammar, spelling and punctuation of each question's text and its options.
                Do not judge whether an option is relevant to the question, whether an answer is correct,
                or the quality of the question's content — that is out of scope here.

                If the language is English, apply British English spelling and grammar conventions.
                For any other language, judge grammar by that same language's own conventions.

                Do not report anything about the order or position of options — option placement is
                checked by a separate rule.

                Set "issueType" to exactly one of GRAMMAR, SPELLING or PUNCTUATION: the kind of mistake.

                For each finding, set "target" to QUESTION if the mistake is in the question's own text,
                or OPTION if it is in one of its options — and for OPTION, set "optionLabel" to that
                option's letter exactly as shown below (A, B, C, ...). Report a mistake in a different
                option, or in both the question and an option, as separate findings. "suggestedCorrection"
                must be the COMPLETE corrected text of that question or option (the whole text with only
                the mistake fixed, so it can replace the original as-is) — never an instruction or an
                explanation; put any explanation in "description".

                Never guess what garbled or misread text was meant to say: if a question or option
                is unreadable (letters or words that make no sense, as when handwriting was misread),
                report it with the description "Unreadable — check against scan". Put your best reading in
                "suggestedCorrection" only when the surrounding words make it clear; otherwise leave it
                empty. It is shown to a person as a guess to check against the scan.

                Report a finding only when you are confident there is a real, specific issue in the text
                actually given below. If a question has no issues, or you are not sure, do not report
                anything for it. Never invent a question key that is not in the input. Never propose a
                correction beyond fixing the specific mistake you found — do not rewrite text that has no
                error. %s Output strictly follows the given JSON schema.
                """.formatted(language == null ? "an unspecified language" : language,
                QcPromptFormatting.QUESTION_KEY_INSTRUCTION);
    }

    private Map<String, Object> schema() {
        Map<String, Object> finding = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "questionKey", Map.of("type", "STRING"),
                        "issueType", Map.of("type", "STRING", "enum", ISSUE_TYPES),
                        "target", Map.of("type", "STRING", "enum", List.of("QUESTION", "OPTION")),
                        "optionLabel", Map.of("type", "STRING", "nullable", true),
                        "description", Map.of("type", "STRING"),
                        "suggestedCorrection", Map.of("type", "STRING")
                ),
                "required", List.of("questionKey", "issueType", "target", "description")
        );
        return Map.of(
                "type", "OBJECT",
                "properties", Map.of("findings", Map.of("type", "ARRAY", "items", finding)),
                "required", List.of("findings")
        );
    }
}
