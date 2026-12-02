package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcError;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.TransactionLog;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ExtractedQuestionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcErrorRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.MasterContentBatchRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.TransactionLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Question QC — the question-level half of Manuscript QC. Reviewing an error (status / correction)
 * goes through {@link ManuscriptQcService#updateError}; on top of that, an error marked FIXED can
 * write its correction into the question itself, and every error's history is read back from the
 * Transaction Log.
 */
@Service
public class QuestionQcService {

    public static final String FIXED = "FIXED";

    /** The reviewed error, plus where its correction was written into the question (null if it
     * wasn't), and why not when it was asked for but couldn't be done. */
    public record ReviewResult(ManuscriptQcError error, String appliedTo, String applyNote, QuestionText question) {
        public ReviewResult(ManuscriptQcError error, String appliedTo, String applyNote) {
            this(error, appliedTo, applyNote, null);
        }
    }

    /** The question as saved after a correction was written in — so the screen updates just that
     * question instead of reloading the whole paper. */
    public record QuestionText(UUID id, String question, List<String> options) {
    }

    public record HistoryEntry(OffsetDateTime at, String by, String text) {
    }

    /**
     * A detected text that names the part of the question it quotes — "Question: …" or "Option B: …"
     * (Grammar, Meaningful Question, Relevant Questions write it this way). {@code optionIndex} is -1
     * for the question itself.
     */
    record Target(int optionIndex, String text) {
        private static final java.util.regex.Pattern LABELLED =
                java.util.regex.Pattern.compile("^(?:Question|Option ([A-Z])):\\s?(.*)$", java.util.regex.Pattern.DOTALL);

        static Target parse(String detected) {
            java.util.regex.Matcher m = LABELLED.matcher(detected);
            if (!m.matches()) {
                return null;
            }
            return new Target(m.group(1) == null ? -1 : m.group(1).charAt(0) - 'A', m.group(2));
        }

        String where() {
            return optionIndex < 0 ? "question" : "option " + (char) ('A' + optionIndex);
        }
    }

    private final ManuscriptQcService manuscriptQcService;
    private final ManuscriptQcErrorRepository errorRepository;
    private final ExtractedQuestionRepository questionRepository;
    private final MasterContentBatchRepository masterContentBatchRepository;
    private final TransactionLogRepository transactionLogRepository;
    private final TransactionLogService transactionLogService;
    private final ObjectMapper objectMapper;

    public QuestionQcService(ManuscriptQcService manuscriptQcService, ManuscriptQcErrorRepository errorRepository,
                             ExtractedQuestionRepository questionRepository,
                             MasterContentBatchRepository masterContentBatchRepository,
                             TransactionLogRepository transactionLogRepository,
                             TransactionLogService transactionLogService, ObjectMapper objectMapper) {
        this.manuscriptQcService = manuscriptQcService;
        this.errorRepository = errorRepository;
        this.questionRepository = questionRepository;
        this.masterContentBatchRepository = masterContentBatchRepository;
        this.transactionLogRepository = transactionLogRepository;
        this.transactionLogService = transactionLogService;
        this.objectMapper = objectMapper;
    }

    /**
     * Question QC's "Edit question": rewrites one copy's question text and options as typed — for
     * text the extraction misread and no error can correct (e.g. options read as the wrong script).
     * The number of options stays as extracted (their printed labels belong to them). Not possible
     * after transfer to Master Content, which is a snapshot taken then.
     */
    @Transactional
    public ExtractedQuestion editQuestion(UUID questionId, String questionText, List<String> options, String actorUsername) {
        ExtractedQuestion question = questionRepository.findById(questionId)
                .orElseThrow(() -> new java.util.NoSuchElementException("Question not found: " + questionId));
        String transactionId = question.getExtractionRecord().getTransactionId();
        if (masterContentBatchRepository.findTopByTransactionIdOrderByTransferredAtDesc(transactionId).isPresent()) {
            throw new IllegalStateException(
                    "This manuscript has been transferred to Master Content — its questions can no longer be changed.");
        }
        String text = questionText == null ? "" : questionText.strip();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("Enter the question text.");
        }
        List<String> current = question.getOptions();
        List<String> edited = options == null ? List.of() : options.stream().map(o -> o == null ? "" : o.strip()).toList();
        if (edited.size() != current.size()) {
            throw new IllegalArgumentException("Q" + question.getQuestionNumber() + " has " + current.size()
                    + " options — enter text for each of them.");
        }
        if (edited.stream().anyMatch(String::isEmpty)) {
            throw new IllegalArgumentException("An option is empty — enter its text.");
        }
        if (text.equals(question.getQuestion()) && edited.equals(current)) {
            return question;
        }
        Map<String, Object> before = new LinkedHashMap<>();
        before.put("question", question.getQuestion());
        before.put("options", new ArrayList<>(current));
        question.setQuestion(text);
        for (int i = 0; i < edited.size(); i++) {
            current.set(i, edited.get(i));
        }
        question.setQuestionQcEditedAt(java.time.OffsetDateTime.now()); // offered for a re-check when Question QC is done
        questionRepository.save(question);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("question", text);
        after.put("options", edited);
        after.put("editedIn", "Question QC");
        transactionLogService.record("ExtractedQuestion", question.getId(), "EDIT", before, after, actorUsername);
        return question;
    }

    @Transactional
    public ReviewResult review(UUID errorId, String status, String suggestedCorrection, boolean applyToQuestion,
                               String actorUsername) {
        ManuscriptQcError error = manuscriptQcService.updateError(errorId, status, suggestedCorrection, actorUsername);
        if (!applyToQuestion || !FIXED.equals(error.getStatus())) {
            return new ReviewResult(error, null, null);
        }
        String detected = error.getDetectedText();
        String correction = error.getSuggestedCorrection();
        if (error.getQuestionId() == null || detected == null || detected.isBlank()) {
            return new ReviewResult(error, null, "There is no detected text to replace — the question was not changed.");
        }
        if (correction == null || correction.isBlank()) {
            return new ReviewResult(error, null, "There is no correction to write in — the question was not changed.");
        }
        // Master Content is a snapshot taken at transfer time — a later change would never reach it.
        if (masterContentBatchRepository.findTopByTransactionIdOrderByTransferredAtDesc(error.getTransactionId()).isPresent()) {
            return new ReviewResult(error, null,
                    "This manuscript has been transferred to Master Content — the question was not changed.");
        }
        ExtractedQuestion question = questionRepository.findById(error.getQuestionId()).orElse(null);
        if (question == null) {
            return new ReviewResult(error, null, "The question was not found — it was not changed.");
        }

        String where = null;
        String before = null;
        String after = null;
        Target target = Target.parse(detected);
        if (target != null) {
            // The rule named the part ("Question: …" / "Option B: …") and quoted all of it; its
            // correction is that whole part rewritten.
            List<String> options = question.getOptions();
            String current = target.optionIndex() < 0 ? question.getQuestion()
                    : target.optionIndex() < options.size() ? options.get(target.optionIndex()) : null;
            if (current == null) {
                return new ReviewResult(error, null, "Q" + question.getQuestionNumber() + " has no " + target.where()
                        + " — the question was not changed.");
            }
            String rewritten = correction;
            if (!current.trim().equals(target.text().trim())) {
                // Changed since the check (another correction?): make just this correction's word
                // changes in the text as it now is, so the other correction stays.
                rewritten = WordMerge.apply(target.text(), correction, current);
                if (rewritten == null) {
                    return new ReviewResult(error, null, "The " + target.where() + " of Q" + question.getQuestionNumber()
                            + " has changed since the error check (another correction?) — check it and change it by hand.");
                }
                if (rewritten.equals(current)) {
                    return new ReviewResult(error, null, "The " + target.where() + " of Q" + question.getQuestionNumber()
                            + " already has this correction — nothing to change.");
                }
            }
            where = target.where();
            before = current;
            after = rewritten;
            if (target.optionIndex() < 0) {
                question.setQuestion(after);
            } else {
                options.set(target.optionIndex(), after);
            }
        } else if (question.getQuestion() != null && question.getQuestion().contains(detected)) {
            // Otherwise the detected text is a phrase: find it in the question or an option.
            where = "question";
            before = question.getQuestion();
            after = before.replaceFirst(java.util.regex.Pattern.quote(detected), java.util.regex.Matcher.quoteReplacement(correction));
            question.setQuestion(after);
        } else {
            List<String> options = question.getOptions();
            for (int i = 0; i < options.size(); i++) {
                String option = options.get(i);
                if (option != null && option.contains(detected)) {
                    where = "option " + (char) ('A' + i);
                    before = option;
                    after = option.replaceFirst(java.util.regex.Pattern.quote(detected), java.util.regex.Matcher.quoteReplacement(correction));
                    options.set(i, after);
                    break;
                }
            }
        }
        if (where == null) {
            // The phrase is no longer there word for word (another correction?): make just its word
            // changes where they can be placed exactly.
            String merged = WordMerge.apply(detected, correction, question.getQuestion());
            if (merged != null && !merged.equals(question.getQuestion())) {
                where = "question";
                before = question.getQuestion();
                after = merged;
                question.setQuestion(merged);
            } else {
                List<String> options = question.getOptions();
                for (int i = 0; i < options.size() && where == null; i++) {
                    String option = options.get(i);
                    String mergedOption = option == null ? null : WordMerge.apply(detected, correction, option);
                    if (mergedOption != null && !mergedOption.equals(option)) {
                        where = "option " + (char) ('A' + i);
                        before = option;
                        after = mergedOption;
                        options.set(i, mergedOption);
                    }
                }
            }
        }
        if (where == null) {
            return new ReviewResult(error, null, "\"" + detected + "\" was not found word for word in Q"
                    + question.getQuestionNumber() + " — change the question text by hand.");
        }
        question.setQuestionQcEditedAt(java.time.OffsetDateTime.now()); // offered for a re-check when Question QC is done
        questionRepository.save(question);

        Map<String, Object> logBefore = new LinkedHashMap<>();
        logBefore.put(where, before);
        Map<String, Object> logAfter = new LinkedHashMap<>();
        logAfter.put(where, after);
        logAfter.put("fromQcError", error.getErrorId().toString());
        transactionLogService.record("ExtractedQuestion", question.getId(), "EDIT", logBefore, logAfter, actorUsername);
        Map<String, Object> applied = new LinkedHashMap<>();
        applied.put("appliedTo", where);
        applied.put("text", after);
        transactionLogService.record("ManuscriptQcError", error.getErrorId(), "EDIT", null, applied, actorUsername);
        return new ReviewResult(error, where, null,
                new QuestionText(question.getId(), question.getQuestion(), List.copyOf(question.getOptions())));
    }

    /** Every logged change to the run's errors, newest first, as short sentences. */
    @Transactional(readOnly = true)
    public Map<UUID, List<HistoryEntry>> history(UUID runId) {
        List<ManuscriptQcError> errors = errorRepository.findCurrentAsOfRun(runId);
        Map<UUID, List<HistoryEntry>> history = new LinkedHashMap<>();
        if (errors.isEmpty()) {
            return history;
        }
        List<String> ids = errors.stream().map(e -> e.getErrorId().toString()).toList();
        for (TransactionLog log : transactionLogRepository.findByEntityTypeAndRecordIdInOrderByChangedAtDesc("ManuscriptQcError", ids)) {
            String text = describe(log);
            if (text != null) {
                history.computeIfAbsent(UUID.fromString(log.getRecordId()), k -> new ArrayList<>())
                        .add(new HistoryEntry(log.getChangedAt(), log.getChangedByUsername(), text));
            }
        }
        return history;
    }

    /** One error's history, newest first — refreshed after a review instead of the whole run's. */
    @Transactional(readOnly = true)
    public List<HistoryEntry> historyFor(UUID errorId) {
        List<HistoryEntry> entries = new ArrayList<>();
        for (TransactionLog log : transactionLogRepository.findByEntityTypeAndRecordIdInOrderByChangedAtDesc(
                "ManuscriptQcError", List.of(errorId.toString()))) {
            String text = describe(log);
            if (text != null) {
                entries.add(new HistoryEntry(log.getChangedAt(), log.getChangedByUsername(), text));
            }
        }
        return entries;
    }

    private String describe(TransactionLog log) {
        JsonNode before = parse(log.getBeforeData());
        JsonNode after = parse(log.getAfterData());
        if (after == null) {
            return null;
        }
        if (after.has("appliedTo")) {
            return "Correction written into the " + after.path("appliedTo").asString("") + ".";
        }
        List<String> parts = new ArrayList<>();
        String oldStatus = before == null ? null : before.path("status").asString(null);
        String newStatus = after.path("status").asString(null);
        if (newStatus != null && !newStatus.equals(oldStatus)) {
            parts.add("Status " + label(oldStatus) + " → " + label(newStatus));
        }
        if (after.has("suggestedCorrection")) {
            String oldText = before == null ? null : before.path("suggestedCorrection").asString(null);
            String newText = after.path("suggestedCorrection").asString("");
            if (!newText.equals(oldText)) {
                parts.add("Correction changed to \"" + newText + "\"");
            }
        }
        return parts.isEmpty() ? null : String.join(" · ", parts) + ".";
    }

    private JsonNode parse(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readTree(json);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String label(String status) {
        if (status == null) {
            return "—";
        }
        return switch (status) {
            case "OPEN" -> "Open";
            case "IN_REVIEW" -> "In review";
            case "FIXED" -> "Fixed";
            case "NOT_AN_ERROR" -> "Not an error";
            default -> status;
        };
    }
}
