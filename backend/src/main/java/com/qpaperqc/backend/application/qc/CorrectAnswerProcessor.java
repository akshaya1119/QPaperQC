package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.application.ai.AiUsageContext;
import com.qpaperqc.backend.infrastructure.config.GeminiProperties;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import com.qpaperqc.backend.infrastructure.storage.FileStorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;
import java.util.stream.StreamSupport;

/**
 * Error Rule Master catalog entry "One of the options is the correct answer" — LLM-based (the
 * only option available today; a PDF knowledge base to verify against is planned for later), no
 * second-pass verification (per the user's explicit call). Checked independently per language.
 *
 * <p>A question whose correct answer depends on an attached diagram (a number series, a figure,
 * a graph — anything image-capture flagged with {@code hasImage}) can't be judged from text
 * alone; the text-only call would otherwise report a spurious "insufficient context" finding. For
 * any such question, this checks it individually with its cropped image attached (see the
 * image-capture feature) instead of folding it into the batched text-only call — bounded cost,
 * since only questions that actually have a captured image ever take this path.
 */
@Component
public class CorrectAnswerProcessor implements QcRuleProcessor {

    private static final Logger log = LoggerFactory.getLogger(CorrectAnswerProcessor.class);

    private final GeminiQcClient geminiQcClient;
    private final FileStorageService fileStorageService;
    private final GeminiProperties geminiProperties;
    private final QcGroupContent groupContent;

    public CorrectAnswerProcessor(GeminiQcClient geminiQcClient, FileStorageService fileStorageService,
                                   GeminiProperties geminiProperties, QcGroupContent groupContent) {
        this.geminiQcClient = geminiQcClient;
        this.fileStorageService = fileStorageService;
        this.geminiProperties = geminiProperties;
        this.groupContent = groupContent;
    }

    @Override
    public String ruleName() {
        return "One of the options is the correct answer";
    }

    @Override
    public String explanation() {
        return """
                Works out the correct answer to each question and compares it with the answer recorded in the manuscript. Reports when the recorded answer is wrong, or when more than one option is correct, together with the answer it worked out.
                Passage questions are answered from their passage; questions with a diagram are judged with the diagram attached.
                Uses AI (single pass, no re-check).""";
    }

    @Override
    public boolean requiresParameter() {
        return false;
    }

    @Override
    public List<DetectedQcError> process(List<ExtractedQuestion> questions, Integer parameter, QcProcessingContext context, boolean visualVerification) {
        List<DetectedQcError> errors = new ArrayList<>();
        QcGroupContent.Session shared = groupContent.open(context);

        for (Map.Entry<String, List<ExtractedQuestion>> entry : QcQuestionGrouping.groupByLanguage(questions).entrySet()) {
            String language = entry.getKey();
            List<ExtractedQuestion> all = entry.getValue();
            if (all.isEmpty()) {
                continue;
            }
            context.markLanguageChecked(language);

            // A question based on a passage / shared figure is answered from it — so it is judged
            // with that passage or figure in front of the model, one call per group. A group with
            // nothing usable to judge against falls back to the standalone paths below.
            List<ExtractedQuestion> group = new ArrayList<>(QcGroupContent.standalone(all));
            for (Map.Entry<Integer, List<ExtractedQuestion>> grouped : QcGroupContent.byGroup(all).entrySet()) {
                QcGroupContent.Shared content = shared.resolve(grouped.getKey(), language, grouped.getValue());
                if (content == null) {
                    group.addAll(grouped.getValue());
                    continue;
                }
                context.progressStore().phase(context.runId(), "Analyzing " + language + " " + content.label() + "…");
                errors.addAll(processShared(grouped.getValue(), content, language));
            }

            List<ExtractedQuestion> withImage = group.stream().filter(q -> q.getImagePath() != null).toList();
            List<ExtractedQuestion> withoutImage = group.stream().filter(q -> q.getImagePath() == null).toList();

            if (!withoutImage.isEmpty()) {
                context.progressStore().phase(context.runId(),
                        "Analyzing " + language + " (" + withoutImage.size() + " question"
                                + (withoutImage.size() == 1 ? "" : "s") + ")…");
                errors.addAll(processTextOnly(withoutImage, language));
            }

            if (!withImage.isEmpty()) {
                errors.addAll(processWithImagesConcurrently(withImage, language, context));
            }
        }
        return errors;
    }

    /**
     * Each image-bearing question needs its own Gemini call (a different image attached each
     * time), unlike the batched text-only path — running them one at a time was taking far too
     * long on a paper with more than a couple of image questions. Bounded concurrency mirrors
     * {@code QuestionExtractionService}'s chunk-extraction pattern, reusing the same
     * {@code extractionConcurrency} setting rather than adding a separate QC-specific knob.
     */
    private List<DetectedQcError> processWithImagesConcurrently(List<ExtractedQuestion> withImage, String language,
                                                                  QcProcessingContext context) {
        ExecutorService executor = Executors.newFixedThreadPool(
                Math.max(1, geminiProperties.extractionConcurrency()));
        try {
            List<CompletableFuture<List<DetectedQcError>>> futures = new ArrayList<>(withImage.size());
            for (ExtractedQuestion question : withImage) {
                CompletableFuture<List<DetectedQcError>> future = CompletableFuture.supplyAsync(() -> {
                    context.progressStore().phase(context.runId(),
                            "Analyzing " + language + " Q" + question.getQuestionNumber() + " (with image)…");
                    return processWithImage(question, language);
                }, AiUsageContext.propagating(executor));
                futures.add(future);
            }

            List<DetectedQcError> errors = new ArrayList<>();
            for (CompletableFuture<List<DetectedQcError>> future : futures) {
                errors.addAll(future.join());
            }
            return errors;
        } finally {
            executor.shutdown();
        }
    }

    private List<DetectedQcError> processTextOnly(List<ExtractedQuestion> group, String language) {
        QcQuestionKeys keys = QcQuestionKeys.of(group);
        String userText = QcPromptFormatting.formatWithOptions(group, keys);
        JsonNode result = geminiQcClient.call(systemPrompt(), userText, schema());
        return buildErrorsFromFindings(result, keys, language);
    }

    private List<DetectedQcError> processShared(List<ExtractedQuestion> members, QcGroupContent.Shared content,
                                                String language) {
        QcQuestionKeys keys = QcQuestionKeys.of(members);
        String userText = content.promptBlock() + "\n" + QcPromptFormatting.formatWithOptions(members, keys);
        String prompt = sharedSystemPrompt(language, content);
        JsonNode result = content.attachment() == null
                ? geminiQcClient.call(prompt, userText, schema())
                : content.attachment().isPdf()
                        ? geminiQcClient.callWithPdf(prompt, userText, content.attachment().bytes(), schema())
                        : geminiQcClient.callWithImage(prompt, userText, content.attachment().bytes(), schema());
        return buildErrorsFromFindings(result, keys, language);
    }

    private List<DetectedQcError> processWithImage(ExtractedQuestion question, String language) {
        byte[] imageBytes;
        try {
            imageBytes = fileStorageService.read(question.getImagePath());
        } catch (Exception e) {
            log.warn("Could not read captured image for question {} ({}), falling back to text-only: {}",
                    question.getQuestionNumber(), language, e.getMessage());
            return processTextOnly(List.of(question), language);
        }

        QcQuestionKeys keys = QcQuestionKeys.of(List.of(question));
        String userText = QcPromptFormatting.formatWithOptions(List.of(question), keys);
        JsonNode result = geminiQcClient.callWithImage(visualSystemPrompt(language), userText, imageBytes, schema());
        return buildErrorsFromFindings(result, keys, language);
    }

    private List<DetectedQcError> buildErrorsFromFindings(JsonNode result, QcQuestionKeys keys, String language) {
        List<DetectedQcError> errors = new ArrayList<>();
        for (JsonNode finding : result.path("findings")) {
            ExtractedQuestion question = keys.find(finding.path("questionKey").asString(null));
            if (question == null) {
                continue;
            }

            String issue = finding.path("issue").asString(null);
            if (issue == null) {
                continue;
            }
            String description = finding.path("description").asString("");
            String believedCorrect = StreamSupport.stream(finding.path("believedCorrectOptions").spliterator(), false)
                    .map(JsonNode::asString)
                    .collect(Collectors.joining(", "));
            String computedAnswer = finding.path("computedAnswer").asString(null);

            // believedCorrect is empty exactly when the model's own computed answer doesn't match
            // ANY of the given options — worth surfacing computedAnswer in that case rather than
            // leaving the suggestion blank, since the model did derive a specific value; it's just
            // not one of the options (which itself points at the options being wrong, not just
            // the recorded answer marker).
            String suggestion = believedCorrect.isBlank()
                    ? (computedAnswer != null && !computedAnswer.isBlank() ? computedAnswer : null)
                    : believedCorrect;

            errors.add(new DetectedQcError(
                    question.getQuestionNumber(), question.getId(), null, language, issue,
                    null, suggestion, description,
                    question.getCorrectAnswer(), suggestion));
        }
        return errors;
    }

    private String systemPrompt() {
        return """
                You are checking multiple-choice exam questions to see whether the recorded correct
                answer is actually correct, using only the question and option text given below — do
                not use outside knowledge beyond ordinary reasoning about the text provided.

                For each question, decide which option (by its letter) correctly answers it, then
                compare against the "Recorded correct answer" given for that question.

                Report a finding with issue "NO_MATCH" if the recorded answer does not match any option
                you believe is correct — set believedCorrectOptions to the option letter(s) you believe
                are actually correct.

                Report a finding with issue "MULTIPLE_MATCH" if you believe more than one option is a
                correct answer to the question — set believedCorrectOptions to all of them.

                Always set computedAnswer to the specific value or answer you derive as correct
                (e.g. the number, word, or short phrase your reasoning arrives at) — even when it
                does not match the text of any given option, in which case leave
                believedCorrectOptions empty. Do not leave computedAnswer blank whenever you have
                actually worked out an answer.

                Do not report anything for a question where the recorded answer matches exactly one
                option you believe is correct, or where you are not confident enough to judge. Never
                invent a question key that is not in the input. %s Output strictly follows the given
                JSON schema.
                """.formatted(QcPromptFormatting.QUESTION_KEY_INSTRUCTION);
    }

    /** Same judgment as {@link #systemPrompt}, for the single-question, image-attached path — a
     * question whose answer depends on a diagram, series, or figure that isn't in the text alone. */
    private String visualSystemPrompt(String language) {
        return """
                You are checking a single multiple-choice exam question (written in %s) to see whether
                the recorded correct answer is actually correct. An image is attached showing the
                diagram, figure, graph, or series this question refers to — use it together with the
                question and option text below to make your judgment. Do not report that context is
                missing or that you cannot determine an answer when the attached image supplies it.

                Decide which option (by its letter) correctly answers the question, then compare
                against the "Recorded correct answer" given below.

                Report a finding with issue "NO_MATCH" if the recorded answer does not match any option
                you believe is correct — set believedCorrectOptions to the option letter(s) you believe
                are actually correct.

                Report a finding with issue "MULTIPLE_MATCH" if you believe more than one option is a
                correct answer to the question — set believedCorrectOptions to all of them.

                Always set computedAnswer to the specific value or answer you derive as correct
                (e.g. the number, word, or short phrase your reasoning arrives at) — even when it
                does not match the text of any given option, in which case leave
                believedCorrectOptions empty. Do not leave computedAnswer blank whenever you have
                actually worked out an answer.

                Do not report anything if the recorded answer matches exactly one option you believe is
                correct, or if you are genuinely not confident even with the image attached. Never
                invent a question key that is not in the input below. %s Output strictly follows the
                given JSON schema.
                """.formatted(language == null ? "an unspecified language" : language,
                QcPromptFormatting.QUESTION_KEY_INSTRUCTION);
    }

    /** Same judgment as {@link #systemPrompt}, for a group of questions answered from a shared
     * passage or figure — which the model must use, since the answers come from it. */
    private String sharedSystemPrompt(String language, QcGroupContent.Shared content) {
        String source = content.isPassage()
                ? "the SHARED PASSAGE given at the top of the input"
                : "the SHARED FIGURE in the attachment (see the note at the top of the input)";
        return """
                You are checking multiple-choice exam questions (written in %s) that are all based on
                %s, to see whether each question's recorded correct answer is actually correct. These
                questions are answered FROM that %s — read it and use it to decide each answer; do not
                report that context is missing.

                For each question, decide which option (by its letter) correctly answers it, then
                compare against the "Recorded correct answer" given for that question.

                Report a finding with issue "NO_MATCH" if the recorded answer does not match any option
                you believe is correct — set believedCorrectOptions to the option letter(s) you believe
                are actually correct.

                Report a finding with issue "MULTIPLE_MATCH" if you believe more than one option is a
                correct answer to the question — set believedCorrectOptions to all of them.

                Always set computedAnswer to the specific answer you derive as correct, even when it
                does not match the text of any given option, in which case leave
                believedCorrectOptions empty.

                Do not report anything for a question where the recorded answer matches exactly one
                option you believe is correct, or where you are not confident enough to judge. Never
                invent a question key that is not in the input. %s Output strictly follows the given
                JSON schema.
                """.formatted(language == null ? "an unspecified language" : language, source,
                content.isPassage() ? "passage" : "figure", QcPromptFormatting.QUESTION_KEY_INSTRUCTION);
    }

    private Map<String, Object> schema() {
        Map<String, Object> finding = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "questionKey", Map.of("type", "STRING"),
                        "issue", Map.of("type", "STRING"),
                        "believedCorrectOptions", Map.of("type", "ARRAY", "items", Map.of("type", "STRING")),
                        "computedAnswer", Map.of("type", "STRING", "nullable", true),
                        "description", Map.of("type", "STRING")
                ),
                "required", List.of("questionKey", "issue", "believedCorrectOptions", "description")
        );
        return Map.of(
                "type", "OBJECT",
                "properties", Map.of("findings", Map.of("type", "ARRAY", "items", finding)),
                "required", List.of("findings")
        );
    }
}
