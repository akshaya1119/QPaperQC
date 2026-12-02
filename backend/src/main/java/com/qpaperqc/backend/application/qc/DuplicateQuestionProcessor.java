package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import com.qpaperqc.backend.infrastructure.storage.FileStorageService;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;

/**
 * Error Rule Master catalog entry "Duplicate question" — two or more questions asking essentially
 * the same thing (minor wording/formatting differences ignored), checked independently per
 * language. A pair is judged on the whole question <em>with its options</em>: same meaning and the
 * same options (in any order) is a <b>Duplicate</b>; questions that look alike but whose options
 * differ are a <b>Probable Duplicate</b> — still an open error, one severity step lower. LLM-based per the user's decision; every first-pass candidate pair is re-checked in
 * isolation by {@link QcSecondPassVerifier} before being persisted, since a batched first pass over
 * 75-100+ questions is the highest-risk call for a false positive.
 *
 * <p>Supports visual verification: an operator who knows a manuscript's questions rely on diagrams
 * (e.g. a Mathematics paper where two problems share near-identical wording but differ only by the
 * figure) can opt into attaching the source PDF to the first pass, so the scan judges duplicates the
 * way a human looking at the actual document would, rather than being blind to anything not present
 * in the extracted text. Off by default — attaching the whole PDF costs meaningfully more than the
 * text-only scan, so it's the operator's call, not an automatic heuristic.
 *
 * <p>When visual verification is OFF, a pair of questions with character-for-character identical
 * text is checked deterministically (zero API cost, zero run-to-run variance) instead of relying on
 * the batched LLM pass to notice it — same reasoning as {@link DuplicateOptionProcessor}. This is
 * deliberately skipped when visual verification is ON: identical wording can still be two genuinely
 * different questions if they rely on different diagrams (the exact false-positive scenario visual
 * verification exists to avoid), so that judgment call is left to the image-aware LLM pass.
 */
@Component
public class DuplicateQuestionProcessor implements QcRuleProcessor {

    private final GeminiQcClient geminiQcClient;
    private final QcSecondPassVerifier secondPassVerifier;
    private final ManuscriptProcessingTransactionRepository transactionRepository;
    private final FileStorageService fileStorageService;

    public DuplicateQuestionProcessor(GeminiQcClient geminiQcClient, QcSecondPassVerifier secondPassVerifier,
                                       ManuscriptProcessingTransactionRepository transactionRepository,
                                       FileStorageService fileStorageService) {
        this.geminiQcClient = geminiQcClient;
        this.secondPassVerifier = secondPassVerifier;
        this.transactionRepository = transactionRepository;
        this.fileStorageService = fileStorageService;
    }

    @Override
    public String ruleName() {
        return "Duplicate question";
    }

    @Override
    public String explanation() {
        return """
                Flags two or more questions that ask essentially the same thing (small wording differences ignored), within each language.
                Each pair is judged with its options: same meaning and same options (any order) is a Duplicate; questions that look alike but have different options are a Probable Duplicate, at a lower severity.
                Exact copies are caught without AI; reworded duplicates are found by AI and re-checked. Tick "Include manuscript images" when questions differ only in their diagrams, so the AI compares the figures too.""";
    }

    @Override
    public boolean requiresParameter() {
        return false;
    }

    @Override
    public boolean supportsVisualVerification() {
        return true;
    }

    @Override
    public List<DetectedQcError> process(List<ExtractedQuestion> questions, Integer parameter, QcProcessingContext context,
                                          boolean visualVerification) {
        List<DetectedQcError> errors = new ArrayList<>();

        // Read once per run, not per language group — same source file either way.
        byte[] manuscriptPdf = visualVerification ? readManuscriptPdf(context.transactionId()) : null;

        for (Map.Entry<String, List<ExtractedQuestion>> entry : QcQuestionGrouping.groupByLanguage(questions).entrySet()) {
            String language = entry.getKey();
            List<ExtractedQuestion> group = entry.getValue();
            if (group.size() < 2) {
                continue;
            }
            context.markLanguageChecked(language);

            QcQuestionKeys keys = QcQuestionKeys.of(group);

            // Deterministic pass first (text-only mode only — see class javadoc on why visual
            // mode must leave identical-text pairs to the image-aware LLM judgment).
            Set<String> alreadyFound = new HashSet<>();
            if (manuscriptPdf == null) {
                for (int[] pairIndex : findExactDuplicates(group)) {
                    ExtractedQuestion a = group.get(pairIndex[0]);
                    ExtractedQuestion b = group.get(pairIndex[1]);
                    if (sameOptions(a, b)) {
                        addPair(errors, a, b, language, false, "both questions have identical text and the same options.");
                    } else {
                        addPair(errors, a, b, language, true, "identical question text, but the options differ.");
                    }
                    alreadyFound.add(pairKey(a.getId(), b.getId()));
                }
            }

            String userText = QcPromptFormatting.formatWithOptions(group, keys);
            JsonNode result;
            if (manuscriptPdf != null) {
                context.progressStore().phase(context.runId(), "Visually scanning " + language + " ("
                        + group.size() + " questions) against the manuscript for duplicates…");
                result = geminiQcClient.callWithPdf(
                        firstPassVisualSystemPrompt(language), userText, manuscriptPdf, firstPassSchema());
            } else {
                context.progressStore().phase(context.runId(),
                        "Scanning " + language + " (" + group.size() + " questions) for duplicates…");
                result = geminiQcClient.call(firstPassSystemPrompt(language), userText, firstPassSchema());
            }

            List<JsonNode> candidatePairs = new ArrayList<>();
            result.path("duplicatePairs").forEach(candidatePairs::add);

            for (int i = 0; i < candidatePairs.size(); i++) {
                JsonNode pair = candidatePairs.get(i);
                ExtractedQuestion questionA = keys.find(pair.path("questionKeyA").asString(null));
                ExtractedQuestion questionB = keys.find(pair.path("questionKeyB").asString(null));
                if (questionA == null || questionB == null || questionA.getId().equals(questionB.getId())
                        || alreadyFound.contains(pairKey(questionA.getId(), questionB.getId()))) {
                    continue;
                }

                context.progressStore().phase(context.runId(), "Verifying candidate " + (i + 1) + " of "
                        + candidatePairs.size() + ": Q" + questionA.getQuestionNumber() + " vs Q" + questionB.getQuestionNumber() + "…");

                Map<String, Object> candidate = new LinkedHashMap<>();
                candidate.put("language", language);
                candidate.put("questionNumberA", questionA.getQuestionNumber());
                candidate.put("questionNumberB", questionB.getQuestionNumber());
                candidate.put("reason", pair.path("reason").asString(""));

                JsonNode verdict = secondPassVerifier.classify(context, ruleName(), candidate,
                        secondPassSystemPrompt(language), secondPassUserText(questionA, questionB), secondPassSchema());
                String kind = verdict.path("verdict").asString("NOT_DUPLICATE");
                String reasoning = verdict.path("reasoning").asString("");
                String reason = reasoning.isBlank() ? String.valueOf(candidate.get("reason")) : reasoning;
                if (VERDICT_DUPLICATE.equals(kind)) {
                    addPair(errors, questionA, questionB, language, false, reason);
                } else if (VERDICT_PROBABLE.equals(kind)) {
                    addPair(errors, questionA, questionB, language, true, reason);
                }
            }
        }
        return errors;
    }

    private static final String VERDICT_DUPLICATE = "DUPLICATE";
    private static final String VERDICT_PROBABLE = "PROBABLE_DUPLICATE";

    /** One error on each question of the pair, each pointing at the other. */
    private static void addPair(List<DetectedQcError> errors, ExtractedQuestion a, ExtractedQuestion b,
                                String language, boolean probable, String reason) {
        String description = (probable ? "Probable duplicate: " : "Duplicate questions found: ")
                + a.getQuestionNumber() + " and " + b.getQuestionNumber() + " — " + reason;
        if (probable) {
            errors.add(DetectedQcError.probableDuplicate(a.getQuestionNumber(), a.getId(), b.getId(), language, description));
            errors.add(DetectedQcError.probableDuplicate(b.getQuestionNumber(), b.getId(), a.getId(), language, description));
        } else {
            errors.add(DetectedQcError.duplicate(a.getQuestionNumber(), a.getId(), b.getId(), language, description));
            errors.add(DetectedQcError.duplicate(b.getQuestionNumber(), b.getId(), a.getId(), language, description));
        }
    }

    /** Same options in any order — compared ignoring case, spacing and a trailing full stop. */
    static boolean sameOptions(ExtractedQuestion a, ExtractedQuestion b) {
        return normalizedOptions(a).equals(normalizedOptions(b));
    }

    private static java.util.Map<String, Integer> normalizedOptions(ExtractedQuestion q) {
        java.util.Map<String, Integer> counts = new java.util.TreeMap<>();
        for (String option : q.getOptions() == null ? List.<String>of() : q.getOptions()) {
            String key = option == null ? "" : option.strip().replaceAll("\\s+", " ").replaceAll("[.।]$", "").toLowerCase(java.util.Locale.ROOT);
            counts.merge(key, 1, Integer::sum);
        }
        return counts;
    }

    /** Every pair of questions in the group with identical (trimmed) text — O(n^2) string
     * comparisons, trivial even for 75-100+ questions. */
    private List<int[]> findExactDuplicates(List<ExtractedQuestion> group) {
        List<int[]> pairs = new ArrayList<>();
        for (int i = 0; i < group.size(); i++) {
            String a = group.get(i).getQuestion() == null ? "" : group.get(i).getQuestion().trim();
            if (a.isEmpty()) {
                continue;
            }
            for (int j = i + 1; j < group.size(); j++) {
                String b = group.get(j).getQuestion() == null ? "" : group.get(j).getQuestion().trim();
                if (a.equals(b)) {
                    pairs.add(new int[] {i, j});
                }
            }
        }
        return pairs;
    }

    private String pairKey(UUID idA, UUID idB) {
        return idA.compareTo(idB) <= 0 ? idA + ":" + idB : idB + ":" + idA;
    }

    private byte[] readManuscriptPdf(String transactionId) {
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));
        return fileStorageService.read(transaction.getFilePath());
    }

    private String firstPassVisualSystemPrompt(String language) {
        return """
                You are looking at the attached manuscript exactly as a human reviewer would, page by
                page, including any diagrams, figures, or handwritten annotations — not just the typed
                question text. Find duplicates among the %s questions: two or more questions that ask
                essentially the same thing.

                Two questions are NOT duplicates if they share similar or even identical wording but
                rely on a different diagram, figure, or value shown only in the image (e.g. two
                "find x in the given figure" problems with different figures) — judge by what the
                complete question, image included, actually asks, not by text pattern alone.

                A reference list of the %s questions with their reference keys, printed numbers, transcribed text and options is
                given below purely so you can report using the correct reference keys — the
                manuscript's actual layout, images, and any handwriting are what your judgment about
                duplication should be based on. Only compare questions within this reference list; the
                manuscript may contain other languages or sections, which are out of scope here.

                Judge each question together with its options (listed in the reference list). Report a
                pair when the questions ask the same thing, whether or not their options are the same
                (a later check sorts out which). Do not report paraphrases that test a related but
                different fact, and do not report a pair just because they cover the same general
                topic. Never invent a question key that is not in the reference list below. If there are no duplicates, report an empty
                list. %s Output strictly follows the given JSON schema.
                """.formatted(language == null ? "questions" : language, language == null ? "these" : language,
                QcPromptFormatting.QUESTION_KEY_INSTRUCTION);
    }

    private String firstPassSystemPrompt(String language) {
        return """
                You are scanning a list of exam questions written in %s, each with its options, for
                duplicates — two or more questions that ask essentially the same thing, ignoring minor
                differences in wording, numbers used as examples, or formatting.

                Judge the whole question: its full meaning together with its options. Report a pair when
                the questions ask the same thing — whether or not their options are the same (a later
                check sorts out which). Do not report paraphrases that test a related but different
                fact, and do not report a pair just because they cover the same general topic. Never invent a question key
                that is not in the input below. If there are no duplicates, report an empty list. %s
                Output strictly follows the given JSON schema.
                """.formatted(language == null ? "an unspecified language" : language,
                QcPromptFormatting.QUESTION_KEY_INSTRUCTION);
    }

    private Map<String, Object> firstPassSchema() {
        Map<String, Object> pair = Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "questionKeyA", Map.of("type", "STRING"),
                        "questionKeyB", Map.of("type", "STRING"),
                        "reason", Map.of("type", "STRING")
                ),
                "required", List.of("questionKeyA", "questionKeyB", "reason")
        );
        return Map.of(
                "type", "OBJECT",
                "properties", Map.of("duplicatePairs", Map.of("type", "ARRAY", "items", pair)),
                "required", List.of("duplicatePairs")
        );
    }

    private String secondPassSystemPrompt(String language) {
        return """
                You are re-checking a single candidate pair of exam questions (written in %s) that an
                earlier pass flagged as possible duplicates. Look only at the two questions given below,
                each with its options. Judge the entire meaning of each question together with its
                options, and answer with one verdict:

                DUPLICATE — the questions mean the same thing AND have the same options (the order of the
                options and minor wording or formatting differences do not matter).
                PROBABLE_DUPLICATE — the questions look alike or ask about the same thing, but their
                options differ, so they may still be two different questions.
                NOT_DUPLICATE — they actually ask different things, even if they are on a similar topic.

                Explain your reasoning briefly, naming what matches and what differs. Output strictly
                follows the given JSON schema.
                """.formatted(language == null ? "an unspecified language" : language);
    }

    private String secondPassUserText(ExtractedQuestion a, ExtractedQuestion b) {
        return "Question " + QcPromptFormatting.formatOneWithOptions(a)
                + "\nQuestion " + QcPromptFormatting.formatOneWithOptions(b);
    }

    private static Map<String, Object> secondPassSchema() {
        return Map.of(
                "type", "OBJECT",
                "properties", Map.of(
                        "verdict", Map.of("type", "STRING",
                                "enum", List.of(VERDICT_DUPLICATE, VERDICT_PROBABLE, "NOT_DUPLICATE")),
                        "reasoning", Map.of("type", "STRING")),
                "required", List.of("verdict", "reasoning"));
    }
}
