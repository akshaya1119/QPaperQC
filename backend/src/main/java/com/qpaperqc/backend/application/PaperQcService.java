package com.qpaperqc.backend.application;

import com.qpaperqc.backend.application.extraction.ExtractionConsistencyCheck;
import com.qpaperqc.backend.application.extraction.PaperLanguage;
import com.qpaperqc.backend.application.extraction.QuestionExtractionService;
import com.qpaperqc.backend.application.extraction.QuestionNumberText;
import com.qpaperqc.backend.application.extraction.QuestionGroupRow;
import com.qpaperqc.backend.application.extraction.QuestionRow;
import com.qpaperqc.backend.application.qc.DetectedQcError;
import com.qpaperqc.backend.application.qc.GeminiQcClient;
import com.qpaperqc.backend.application.qc.NumberOfQuestionsProcessor;
import com.qpaperqc.backend.application.qc.QcProcessingContext;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestionGroup;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractionRecord;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PaperConfigMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ExtractionRecordRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcErrorRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcRunRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.MasterContentBatchRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.PaperConfigMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.SubjectMasterRepository;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Paper QC — the paper-level half of Manuscript QC. Shows every extracted question in paper order
 * with markers where question numbers are missing, lets a person type in the questions the
 * extraction missed (before or after a specific question), and re-checks the "Number of Questions"
 * rule after saving. The re-check is not stored as a QC run: the latest run is what Question QC
 * reviews, and a count-only run would hide its question-level errors.
 */
@Service
public class PaperQcService {

    public static final String BEFORE = "BEFORE";
    public static final String AFTER = "AFTER";

    /** The paper as Paper QC shows it. */
    public record PaperView(ExtractionRecord record, ManuscriptProcessingTransaction transaction,
                            List<ExtractionConsistencyCheck.Gap> gaps, int missingCount,
                            Map<String, Integer> foundCounts, boolean locked,
                            List<PaperNumbering.Misread> misreads, String lockReason, boolean unlockable) {
    }

    static final String QUESTION_QC_STARTED =
            "Paper QC is locked because Question QC has started on this manuscript. An Administrator can unlock it.";

    /** One question to add; a translated pair is added as two copies with the same number. */
    public record NewQuestion(String questionNumber, String language, String layout, String printColumn,
                              Integer pageNumber, String question, List<String> options, String correctAnswer) {
    }

    public record Insertion(UUID anchorQuestionId, String position, List<NewQuestion> copies) {
    }

    /** Outcome of the "Number of Questions" rule. */
    public record CountCheck(boolean passed, int expected, Map<String, Integer> found, List<String> problems) {
    }

    private final QuestionExtractionService questionExtractionService;
    private final ExtractionRecordRepository extractionRecordRepository;
    private final ManuscriptProcessingTransactionRepository transactionRepository;
    private final MasterContentBatchRepository masterContentBatchRepository;
    private final PaperConfigMasterRepository paperConfigMasterRepository;
    private final NumberOfQuestionsProcessor numberOfQuestionsProcessor;
    private final TransactionLogService transactionLogService;
    private final ManuscriptQcRunRepository qcRunRepository;

    private final ManuscriptQcErrorRepository qcErrorRepository;
    private final SubjectMasterRepository subjectMasterRepository;

    public PaperQcService(QuestionExtractionService questionExtractionService,
                          ExtractionRecordRepository extractionRecordRepository,
                          ManuscriptProcessingTransactionRepository transactionRepository,
                          MasterContentBatchRepository masterContentBatchRepository,
                          PaperConfigMasterRepository paperConfigMasterRepository,
                          NumberOfQuestionsProcessor numberOfQuestionsProcessor,
                          TransactionLogService transactionLogService,
                          ManuscriptQcRunRepository qcRunRepository,
                          ManuscriptQcErrorRepository qcErrorRepository,
                          SubjectMasterRepository subjectMasterRepository) {
        this.qcErrorRepository = qcErrorRepository;
        this.subjectMasterRepository = subjectMasterRepository;
        this.questionExtractionService = questionExtractionService;
        this.extractionRecordRepository = extractionRecordRepository;
        this.transactionRepository = transactionRepository;
        this.masterContentBatchRepository = masterContentBatchRepository;
        this.paperConfigMasterRepository = paperConfigMasterRepository;
        this.numberOfQuestionsProcessor = numberOfQuestionsProcessor;
        this.transactionLogService = transactionLogService;
        this.qcRunRepository = qcRunRepository;
    }

    public PaperView load(String transactionId) {
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));
        ExtractionRecord record = questionExtractionService.getLatestExtractionRecord(transactionId);
        if (record == null) {
            throw new NoSuchElementException("No extracted questions for " + transactionId);
        }
        List<QuestionRow> rows = record.getQuestions().stream().map(PaperQcService::toRow).toList();
        boolean bilingual = isBilingual(transaction);
        Map<String, Integer> found = NumberOfQuestionsProcessor.foundCounts(record.getQuestions());
        if (PaperNumbering.applies(rows, transaction.isSectionedPaper())) {
            PaperNumbering.Result numbering = PaperNumbering.analyse(rows, bilingual, expectedCount(transactionId));
            return new PaperView(record, transaction, numbering.gaps(), numbering.missingCount(), found,
                    lockReason(transaction) != null, numbering.misreads(), lockReason(transaction), unlockable(transaction));
        }
        int missing = ExtractionConsistencyCheck.countMissing(ExtractionConsistencyCheck.findMissing(rows, bilingual));
        return new PaperView(record, transaction, ExtractionConsistencyCheck.findGaps(rows, bilingual), missing,
                found, lockReason(transaction) != null, List.of(), lockReason(transaction), unlockable(transaction));
    }

    /** The paper's number of questions, from the Paper Config of its latest error check — if any. */
    private Integer expectedCount(String transactionId) {
        return qcRunRepository.findTopByTransactionIdOrderByExecutedAtDesc(transactionId)
                .map(run -> run.getPaperConfigId())
                .flatMap(id -> id == null ? java.util.Optional.empty() : paperConfigMasterRepository.findById(id))
                .map(PaperConfigMaster::getNumberOfQuestions)
                .orElse(null);
    }

    /** How many questions look missing — for the "Paper status" column on the Manuscript QC list. */
    public Integer missingCount(String transactionId) {
        ExtractionRecord record = questionExtractionService.getLatestExtractionRecord(transactionId);
        if (record == null) {
            return null;
        }
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId).orElse(null);
        boolean bilingual = transaction != null && isBilingual(transaction);
        List<QuestionRow> rows = record.getQuestions().stream().map(PaperQcService::toRow).toList();
        if (transaction != null && PaperNumbering.applies(rows, transaction.isSectionedPaper())) {
            // Missing questions plus misread numbers — both are fixed in Paper QC.
            PaperNumbering.Result numbering = PaperNumbering.analyse(rows, bilingual, expectedCount(transactionId));
            return numbering.missingCount() + numbering.misreads().size();
        }
        return ExtractionConsistencyCheck.countMissing(ExtractionConsistencyCheck.findMissing(rows, bilingual));
    }

    @Transactional
    public void insert(String transactionId, List<Insertion> insertions, String actorUsername) {
        if (insertions == null || insertions.isEmpty()) {
            throw new IllegalArgumentException("Nothing to save — add a question first.");
        }
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));
        ExtractionRecord record = questionExtractionService.getLatestExtractionRecord(transactionId);
        if (record == null) {
            throw new NoSuchElementException("No extracted questions for " + transactionId);
        }
        // Master Content is a snapshot taken at transfer time — a question added after it would
        // silently never reach typesetting or jumbling.
        requireEditable(transaction, "Questions can't be added after this manuscript has been transferred to Master Content.");
        record = extractionRecordRepository.findById(record.getId()).orElseThrow();

        List<ExtractedQuestion> existing = new ArrayList<>(record.getQuestions());
        Map<UUID, Integer> positionById = new HashMap<>();
        for (int i = 0; i < existing.size(); i++) {
            positionById.put(existing.get(i).getId(), i);
        }
        Map<String, List<ExtractedQuestion>> added = new HashMap<>();
        List<Map<String, Object>> logged = new ArrayList<>();
        for (Insertion insertion : insertions) {
            Integer anchorPosition = positionById.get(insertion.anchorQuestionId());
            if (anchorPosition == null) {
                throw new IllegalArgumentException("The question to insert next to was not found — reload the paper.");
            }
            boolean before = BEFORE.equals(insertion.position());
            if (!before && !AFTER.equals(insertion.position())) {
                throw new IllegalArgumentException("Position must be BEFORE or AFTER.");
            }
            if (insertion.copies() == null || insertion.copies().isEmpty()) {
                throw new IllegalArgumentException("A question to add has no text.");
            }
            ExtractedQuestion anchor = existing.get(anchorPosition);
            for (NewQuestion copy : insertion.copies()) {
                ExtractedQuestion question = build(copy, anchor, groupFor(existing, anchorPosition, before, copy.language()));
                record.addQuestion(question);
                added.computeIfAbsent(anchor.getId() + ":" + (before ? BEFORE : AFTER), k -> new ArrayList<>()).add(question);
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("questionNumber", question.getQuestionNumber());
                entry.put("language", question.getLanguage());
                entry.put("pageNumber", question.getPageNumber());
                entry.put("printColumn", question.getPrintColumn());
                entry.put("position", (before ? "before Q" : "after Q") + anchor.getQuestionNumber()
                        + (anchor.getLanguage() == null ? "" : " (" + anchor.getLanguage() + ")"));
                entry.put("question", question.getQuestion());
                entry.put("options", question.getOptions());
                logged.add(entry);
            }
        }

        // Re-number the paper order with the new questions in place.
        List<ExtractedQuestion> ordered = new ArrayList<>();
        for (ExtractedQuestion question : existing) {
            ordered.addAll(added.getOrDefault(question.getId() + ":" + BEFORE, List.of()));
            ordered.add(question);
            ordered.addAll(added.getOrDefault(question.getId() + ":" + AFTER, List.of()));
        }
        for (int i = 0; i < ordered.size(); i++) {
            ordered.get(i).setSequenceIndex(i);
        }
        record.getQuestions().sort(java.util.Comparator.comparingInt(ExtractedQuestion::getSequenceIndex));
        record.setQuestionCount(ordered.size());
        record.setReviewNotes(refreshedReviewNotes(record, existing, ordered, isBilingual(transaction)));
        extractionRecordRepository.save(record);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("transactionId", transactionId);
        details.put("addedQuestions", logged);
        transactionLogService.record("PaperQc", transactionId, "ADD", null, details, actorUsername);
        markPaperChanged(transaction);
    }

    /**
     * Deletes questions from the paper completely — e.g. a duplicate the extraction produced, or both
     * copies of a translated pair. Their error-check results go too. Not possible after transfer to
     * Master Content. Logged with the deleted text, so the Transaction Log keeps what was removed.
     */
    @Transactional
    public void delete(String transactionId, List<UUID> questionIds, String actorUsername) {
        if (questionIds == null || questionIds.isEmpty()) {
            throw new IllegalArgumentException("Choose a question to delete.");
        }
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));
        requireEditable(transaction, "Questions can't be deleted after this manuscript has been transferred to Master Content.");
        ExtractionRecord latest = questionExtractionService.getLatestExtractionRecord(transactionId);
        if (latest == null) {
            throw new NoSuchElementException("No extracted questions for " + transactionId);
        }
        ExtractionRecord record = extractionRecordRepository.findById(latest.getId()).orElseThrow();
        List<ExtractedQuestion> before = new ArrayList<>(record.getQuestions());
        Set<UUID> ids = new java.util.HashSet<>(questionIds);
        List<ExtractedQuestion> doomed = before.stream().filter(q -> ids.contains(q.getId())).toList();
        if (doomed.size() != ids.size()) {
            throw new IllegalArgumentException("A question to delete was not found — reload the paper.");
        }

        List<Map<String, Object>> logged = new ArrayList<>();
        for (ExtractedQuestion question : doomed) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("questionNumber", question.getQuestionNumber());
            entry.put("language", question.getLanguage());
            entry.put("pageNumber", question.getPageNumber());
            entry.put("question", question.getQuestion());
            entry.put("options", new ArrayList<>(question.getOptions()));
            entry.put("qcErrorsRemoved", qcErrorRepository.deleteByQuestionId(question.getId()));
            qcErrorRepository.clearRelatedQuestion(question.getId());
            logged.add(entry);
            record.getQuestions().remove(question); // orphan removal deletes it (options go with it)
        }
        List<ExtractedQuestion> after = new ArrayList<>(record.getQuestions());
        after.sort(java.util.Comparator.comparingInt(ExtractedQuestion::getSequenceIndex));
        for (int i = 0; i < after.size(); i++) {
            after.get(i).setSequenceIndex(i);
        }
        record.setQuestionCount(after.size());
        record.setReviewNotes(refreshedReviewNotes(record, before, after, isBilingual(transaction)));
        extractionRecordRepository.save(record);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("transactionId", transactionId);
        details.put("deletedQuestions", logged);
        transactionLogService.record("PaperQc", transactionId, "DELETE", details, null, actorUsername);
        markPaperChanged(transaction);
    }

    /**
     * Rewrites one question copy completely — its text and its options (adding or removing options
     * as needed; at least two). Option markers keep the printed style for the options that had one.
     * Not possible after transfer to Master Content.
     */
    @Transactional
    public ExtractedQuestion edit(String transactionId, UUID questionId, String questionText, List<String> options,
                                  String actorUsername) {
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));
        requireEditable(transaction, "Questions can't be changed after this manuscript has been transferred to Master Content.");
        ExtractionRecord latest = questionExtractionService.getLatestExtractionRecord(transactionId);
        if (latest == null) {
            throw new NoSuchElementException("No extracted questions for " + transactionId);
        }
        ExtractionRecord record = extractionRecordRepository.findById(latest.getId()).orElseThrow();
        ExtractedQuestion question = record.getQuestions().stream().filter(q -> q.getId().equals(questionId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("The question was not found — reload the paper."));
        String text = questionText == null ? "" : questionText.strip();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("Enter the question text.");
        }
        List<String> cleaned = options == null ? List.of()
                : options.stream().map(o -> o == null ? "" : o.strip()).filter(o -> !o.isEmpty()).toList();
        if (cleaned.size() < 2) {
            throw new IllegalArgumentException("A question needs at least two options.");
        }

        Map<String, Object> was = new LinkedHashMap<>();
        was.put("questionNumber", question.getQuestionNumber());
        was.put("language", question.getLanguage());
        was.put("question", question.getQuestion());
        was.put("options", new ArrayList<>(question.getOptions()));

        List<String> labels = question.getOptionLabels();
        question.setQuestion(text);
        question.getOptions().clear();
        question.getOptions().addAll(cleaned);
        List<String> keptLabels = labels.size() >= cleaned.size() ? new ArrayList<>(labels.subList(0, cleaned.size())) : new ArrayList<>();
        question.getOptionLabels().clear();
        question.getOptionLabels().addAll(keptLabels);
        extractionRecordRepository.save(record);

        Map<String, Object> now = new LinkedHashMap<>();
        now.put("questionNumber", question.getQuestionNumber());
        now.put("language", question.getLanguage());
        now.put("question", question.getQuestion());
        now.put("options", new ArrayList<>(question.getOptions()));
        transactionLogService.record("ExtractedQuestion", question.getId(), "EDIT", was, now, actorUsername);
        markPaperChanged(transaction);
        return question;
    }

    /** Question QC then needs an error check run after this moment — see {@link QcOrderService}. */
    private void markPaperChanged(ManuscriptProcessingTransaction transaction) {
        transaction.setPaperQcChangedAt(java.time.OffsetDateTime.now());
        transactionRepository.save(transaction);
    }

    /**
     * Changes a question's number (e.g. a misread one) and moves it to its place: next to the other
     * language's copy with the same number on a translated paper, else among the same language's
     * questions in number order. A question already in the right place stays put; the same number
     * again just moves an out-of-order question into place.
     */
    @Transactional
    public void renumber(String transactionId, UUID questionId, String newNumber, String actorUsername) {
        String number = newNumber == null ? "" : QuestionNumberText.clean(newNumber);
        if (number == null || number.isBlank()) {
            throw new IllegalArgumentException("Enter the question number.");
        }
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));
        ExtractionRecord latest = questionExtractionService.getLatestExtractionRecord(transactionId);
        if (latest == null) {
            throw new NoSuchElementException("No extracted questions for " + transactionId);
        }
        requireEditable(transaction, "Question numbers can't be changed after this manuscript has been transferred to Master Content.");
        ExtractionRecord record = extractionRecordRepository.findById(latest.getId()).orElseThrow();
        List<ExtractedQuestion> ordered = new ArrayList<>(record.getQuestions());
        ordered.sort(java.util.Comparator.comparingInt(ExtractedQuestion::getSequenceIndex));
        ExtractedQuestion question = ordered.stream().filter(q -> q.getId().equals(questionId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("The question was not found — reload the paper."));
        String oldNumber = question.getQuestionNumber();
        int oldPosition = ordered.indexOf(question);
        // The same number again just moves an out-of-order question into place.
        List<ExtractedQuestion> before = new ArrayList<>(ordered);
        question.setQuestionNumber(number);

        ordered = reorder(ordered, question, isBilingual(transaction));
        for (int i = 0; i < ordered.size(); i++) {
            ordered.get(i).setSequenceIndex(i);
        }
        record.getQuestions().sort(java.util.Comparator.comparingInt(ExtractedQuestion::getSequenceIndex));
        record.setReviewNotes(refreshedReviewNotes(record, before, ordered, isBilingual(transaction)));
        extractionRecordRepository.save(record);

        Map<String, Object> was = new LinkedHashMap<>();
        was.put("questionNumber", oldNumber);
        was.put("language", question.getLanguage());
        was.put("position", oldPosition + 1);
        Map<String, Object> now = new LinkedHashMap<>();
        now.put("questionNumber", number);
        now.put("language", question.getLanguage());
        now.put("position", ordered.indexOf(question) + 1);
        transactionLogService.record("ExtractedQuestion", question.getId(), "EDIT", was, now, actorUsername);
        markPaperChanged(transaction);
    }

    /**
     * The paper order with {@code question} (already given its new number) in its place. On a
     * translated paper it moves together with its other-language copy beside it, or goes next to
     * that copy if it is elsewhere; otherwise into number order among the same language's
     * questions, right after the one numbered closest below it. Left where it is when already there.
     */
    static List<ExtractedQuestion> reorder(List<ExtractedQuestion> ordered, ExtractedQuestion question, boolean bilingual) {
        String key = ExtractionConsistencyCheck.numberKey(question.getQuestionNumber());
        int current = ordered.indexOf(question);
        List<ExtractedQuestion> unit = new ArrayList<>(List.of(question));
        if (bilingual) {
            for (int j : new int[] {current - 1, current + 1}) {
                if (j >= 0 && j < ordered.size() && isTranslation(ordered.get(j), question, key)) {
                    if (j < current) {
                        unit.add(0, ordered.get(j));
                    } else {
                        unit.add(ordered.get(j));
                    }
                    break;
                }
            }
            if (unit.size() == 1) {
                // Its translation is elsewhere: go beside it, in the paper's language order.
                for (int i = 0; i < ordered.size(); i++) {
                    if (isTranslation(ordered.get(i), question, key)) {
                        List<ExtractedQuestion> result = new ArrayList<>(ordered);
                        result.remove(question);
                        int at = result.indexOf(ordered.get(i));
                        result.add(languageComesFirst(ordered, question.getLanguage()) ? at : at + 1, question);
                        return result;
                    }
                }
            }
        }
        Integer n = numeric(key);
        if (n == null) {
            return ordered;
        }
        // Right after the same language's question numbered closest below it (with its translation),
        // else before the first one above it.
        List<ExtractedQuestion> rest = new ArrayList<>(ordered);
        rest.removeAll(unit);
        int below = -1;
        int above = -1;
        for (int i = 0; i < rest.size(); i++) {
            ExtractedQuestion other = rest.get(i);
            Integer m = numeric(ExtractionConsistencyCheck.numberKey(other.getQuestionNumber()));
            if (!sameLanguage(other, question, bilingual) || m == null) {
                continue;
            }
            if (m < n && (below < 0 || m >= numeric(ExtractionConsistencyCheck.numberKey(rest.get(below).getQuestionNumber())))) {
                below = i;
            }
            if (m > n && above < 0) {
                above = i;
            }
        }
        int at;
        if (below >= 0) {
            at = below + 1;
            ExtractedQuestion anchor = rest.get(below);
            if (bilingual && at < rest.size() && isTranslation(rest.get(at), anchor,
                    ExtractionConsistencyCheck.numberKey(anchor.getQuestionNumber()))) {
                at++;
            }
        } else if (above >= 0) {
            at = above;
            ExtractedQuestion anchor = rest.get(above);
            if (bilingual && at > 0 && isTranslation(rest.get(at - 1), anchor,
                    ExtractionConsistencyCheck.numberKey(anchor.getQuestionNumber()))) {
                at--;
            }
        } else {
            return ordered;
        }
        rest.addAll(at, unit);
        return rest;
    }

    private static boolean isTranslation(ExtractedQuestion candidate, ExtractedQuestion question, String key) {
        return candidate != question && !java.util.Objects.equals(candidate.getLanguage(), question.getLanguage())
                && key.equals(ExtractionConsistencyCheck.numberKey(candidate.getQuestionNumber()));
    }

    private static boolean languageComesFirst(List<ExtractedQuestion> ordered, String language) {
        for (int i = 0; i + 1 < ordered.size(); i++) {
            ExtractedQuestion a = ordered.get(i);
            ExtractedQuestion b = ordered.get(i + 1);
            if (!java.util.Objects.equals(a.getLanguage(), b.getLanguage())
                    && ExtractionConsistencyCheck.numberKey(a.getQuestionNumber())
                            .equals(ExtractionConsistencyCheck.numberKey(b.getQuestionNumber()))) {
                return java.util.Objects.equals(a.getLanguage(), language);
            }
        }
        return "ENGLISH".equalsIgnoreCase(language);
    }

    private static boolean sameLanguage(ExtractedQuestion a, ExtractedQuestion b, boolean bilingual) {
        return !bilingual || java.util.Objects.equals(a.getLanguage(), b.getLanguage());
    }

    private static Integer numeric(String key) {
        return key != null && key.matches("\\d{1,6}") ? Integer.valueOf(key) : null;
    }

    /** Runs the "Number of Questions" rule against the paper as it is now. */
    public CountCheck checkCount(String transactionId, UUID paperConfigId) {
        PaperConfigMaster paperConfig = paperConfigMasterRepository.findById(paperConfigId)
                .orElseThrow(() -> new IllegalArgumentException("Select a Paper Config."));
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));
        ExtractionRecord record = questionExtractionService.getLatestExtractionRecord(transactionId);
        List<ExtractedQuestion> questions = record != null ? record.getQuestions() : List.of();
        QcProcessingContext context = new QcProcessingContext(transactionId, null, null, null,
                transaction.getLanguage(), paperConfig, null, new LinkedHashSet<>(), List.of());
        List<DetectedQcError> errors;
        try {
            errors = numberOfQuestionsProcessor.process(questions, null, context, false);
        } finally {
            MDC.remove(GeminiQcClient.MDC_LANGUAGE);
        }
        return new CountCheck(errors.isEmpty(), paperConfig.getNumberOfQuestions(),
                NumberOfQuestionsProcessor.foundCounts(questions),
                errors.stream().map(DetectedQcError::description).toList());
    }

    private boolean isLocked(String transactionId) {
        return masterContentBatchRepository.findTopByTransactionIdOrderByTransferredAtDesc(transactionId).isPresent();
    }

    /** Why Paper QC is read-only, or null: transferred to Master Content, or Question QC has started. */
    private String lockReason(ManuscriptProcessingTransaction transaction) {
        if (isLocked(transaction.getTransactionId())) {
            return "This manuscript has been transferred to Master Content.";
        }
        return transaction.getQuestionQcStartedAt() != null ? QUESTION_QC_STARTED : null;
    }

    /** Locked only because Question QC has started — the lock an Administrator may lift. */
    private boolean unlockable(ManuscriptProcessingTransaction transaction) {
        return transaction.getQuestionQcStartedAt() != null && !isLocked(transaction.getTransactionId());
    }

    /** Throws (409) when Paper QC may not change this manuscript; {@code transferred} is the Master Content message. */
    private void requireEditable(ManuscriptProcessingTransaction transaction, String transferred) {
        if (isLocked(transaction.getTransactionId())) {
            throw new IllegalStateException(transferred);
        }
        if (transaction.getQuestionQcStartedAt() != null) {
            throw new IllegalStateException(QUESTION_QC_STARTED);
        }
    }

    /**
     * Administrator only (checked by the controller): reopens Paper QC after Question QC has started.
     * All reviewed work in Question QC is lost — the screen warns first — because the paper must then
     * be error-checked again in full: marking it changed closes Question QC until a new check has run.
     */
    @Transactional
    public void unlock(String transactionId, String reason, String actorUsername) {
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));
        if (!unlockable(transaction)) {
            throw new IllegalStateException("Paper QC is not locked by Question QC on this manuscript.");
        }
        String why = reason == null ? "" : reason.strip();
        if (why.isEmpty()) {
            throw new IllegalArgumentException("Enter the reason for unlocking Paper QC.");
        }
        Map<String, Object> was = new LinkedHashMap<>();
        was.put("questionQcStartedAt", String.valueOf(transaction.getQuestionQcStartedAt()));
        transaction.setQuestionQcStartedAt(null);
        markPaperChanged(transaction);
        Map<String, Object> now = new LinkedHashMap<>();
        now.put("paperQc", "UNLOCKED");
        now.put("reason", why);
        now.put("effect", "Question QC's reviewed work is discarded; a full error check is needed again.");
        transactionLogService.record("PaperQcUnlock", transactionId, "EDIT", was, now, actorUsername);
    }

    /**
     * The person's answer to the language check: for each question whose script disagrees with its
     * label, {@code change} sets the label to the script's language, otherwise the label is kept.
     * Either way the question is no longer asked about. A passage/figure shared only by changed
     * questions follows them, so the group and its questions keep the same language.
     */
    @Transactional
    public void decideLanguage(String transactionId, List<UUID> questionIds, boolean change, String actorUsername) {
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));
        requireEditable(transaction, "Languages can't be changed after this manuscript has been transferred to Master Content.");
        ExtractionRecord latest = questionExtractionService.getLatestExtractionRecord(transactionId);
        if (latest == null) {
            throw new NoSuchElementException("No extracted questions for " + transactionId);
        }
        ExtractionRecord record = extractionRecordRepository.findById(latest.getId()).orElseThrow();
        java.util.Set<UUID> wanted = new java.util.HashSet<>(questionIds == null ? List.of() : questionIds);
        boolean changedAny = false;
        for (ExtractedQuestion question : record.getQuestions()) {
            if (!wanted.contains(question.getId()) || question.getScriptLanguage() == null) {
                continue;
            }
            String label = question.getLanguage();
            String script = question.getScriptLanguage();
            Map<String, Object> was = new LinkedHashMap<>();
            was.put("questionNumber", question.getQuestionNumber());
            was.put("language", label);
            was.put("scriptLanguage", script);
            if (change) {
                question.setLanguage(script);
                changedAny = true;
            }
            question.setScriptLanguage(null);
            Map<String, Object> now = new LinkedHashMap<>();
            now.put("language", question.getLanguage());
            now.put("languageCheck", change ? "CHANGED" : "KEPT");
            transactionLogService.record("ExtractedQuestion", question.getId(), "EDIT", was, now, actorUsername);
            if (change && question.getGroupNumber() != null) {
                followGroup(record, question.getGroupNumber(), label, script);
            }
        }
        extractionRecordRepository.save(record);
        if (changedAny) {
            markPaperChanged(transaction);
        }
    }

    /** Moves a group to {@code to} once none of its questions is still labelled {@code from}. */
    private static void followGroup(ExtractionRecord record, int groupNumber, String from, String to) {
        boolean anyLeft = record.getQuestions().stream()
                .anyMatch(q -> Integer.valueOf(groupNumber).equals(q.getGroupNumber()) && Objects.equals(from, q.getLanguage()));
        if (anyLeft) {
            return;
        }
        record.getGroups().stream()
                .filter(g -> g.getGroupNumber() == groupNumber && Objects.equals(from, g.getLanguage()))
                .forEach(g -> g.setLanguage(to));
    }

    /**
     * Corrects the subject chosen at Receiving Manuscript (6016.pdf, a Geography paper, was received
     * as "Hindi"). Allowed until the manuscript is in Master Content — also after Question QC has
     * started, since no question changes. Only the subject rules need to run again: the paper is
     * marked changed, so Question QC waits for an error check, and a check of just "Relevant
     * Questions" replaces that rule's results while every other rule's reviewed errors stay.
     */
    @Transactional
    public void changeSubject(String transactionId, UUID subjectId, String actorUsername) {
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));
        if (isLocked(transactionId)) {
            throw new IllegalStateException("The subject can't be changed after this manuscript has been transferred to Master Content.");
        }
        if (subjectId == null || !subjectMasterRepository.existsById(subjectId)) {
            throw new IllegalArgumentException("Select a subject.");
        }
        if (subjectId.equals(transaction.getSubjectId())) {
            return;
        }
        Map<String, Object> was = new LinkedHashMap<>();
        was.put("subject", subjectName(transaction.getSubjectId()));
        transaction.setSubjectId(subjectId);
        markPaperChanged(transaction);
        Map<String, Object> now = new LinkedHashMap<>();
        now.put("subject", subjectName(subjectId));
        now.put("changedIn", "Paper QC");
        transactionLogService.record("Manuscript", transactionId, "EDIT", was, now, actorUsername);
    }

    private String subjectName(UUID subjectId) {
        return subjectId == null ? null : subjectMasterRepository.findById(subjectId)
                .map(com.qpaperqc.backend.infrastructure.persistence.tenant.entity.SubjectMaster::getSubjectName).orElse(null);
    }

    /** How many questions still wait for the language check — the error check can't start until it is 0. */
    @Transactional(readOnly = true)
    public int pendingLanguageChecks(String transactionId) {
        ExtractionRecord record = questionExtractionService.getLatestExtractionRecord(transactionId);
        return record == null ? 0 : (int) record.getQuestions().stream().filter(q -> q.getScriptLanguage() != null).count();
    }

    private static boolean isBilingual(ManuscriptProcessingTransaction transaction) {
        return PaperLanguage.fromValueOrDefault(transaction.getLanguage()) == PaperLanguage.BILINGUAL;
    }

    private static ExtractedQuestion build(NewQuestion copy, ExtractedQuestion anchor, Integer groupNumber) {
        String number = copy.questionNumber() == null ? "" : QuestionNumberText.clean(copy.questionNumber());
        String text = copy.question() == null ? "" : copy.question().trim();
        if (number.isEmpty()) {
            throw new IllegalArgumentException("Enter the question number.");
        }
        if (text.isEmpty()) {
            throw new IllegalArgumentException("Enter the text of Q" + number + ".");
        }
        List<String> options = copy.options() == null ? List.of()
                : copy.options().stream().map(o -> o == null ? "" : o.trim()).filter(o -> !o.isEmpty()).toList();
        if (options.size() < 2) {
            throw new IllegalArgumentException("Q" + number + " needs at least two options.");
        }
        ExtractedQuestion question = new ExtractedQuestion();
        question.setQuestionNumber(number);
        question.setLanguage(blankToNull(copy.language()) != null ? copy.language().trim().toUpperCase() : anchor.getLanguage());
        question.setQuestion(text);
        question.setOptions(new ArrayList<>(options));
        // Option markers follow the anchor's printed style ((A)…(D) or (1)…(4)) when it has one per option.
        List<String> anchorLabels = anchor.getOptionLabels();
        question.setOptionLabels(anchorLabels.size() >= options.size()
                ? new ArrayList<>(anchorLabels.subList(0, options.size())) : new ArrayList<>());
        question.setCorrectAnswer(blankToNull(copy.correctAnswer()));
        question.setPageNumber(copy.pageNumber() != null ? copy.pageNumber() : anchor.getPageNumber());
        question.setLayout(blankToNull(copy.layout()) != null ? copy.layout() : anchor.getLayout());
        question.setPrintColumn(blankToNull(copy.printColumn()) != null ? copy.printColumn() : anchor.getPrintColumn());
        question.setGroupNumber(groupNumber);
        return question;
    }

    /**
     * A question added inside a passage / shared-figure group (its neighbours on both sides, in its
     * language, belong to the same group) joins that group, so the group stays together.
     */
    private static Integer groupFor(List<ExtractedQuestion> questions, int anchorPosition, boolean before, String language) {
        ExtractedQuestion anchor = questions.get(anchorPosition);
        if (anchor.getGroupNumber() == null) {
            return null;
        }
        int step = before ? -1 : 1;
        for (int i = anchorPosition + step; i >= 0 && i < questions.size(); i += step) {
            ExtractedQuestion neighbour = questions.get(i);
            if (language == null || neighbour.getLanguage() == null || language.equalsIgnoreCase(neighbour.getLanguage())) {
                return anchor.getGroupNumber().equals(neighbour.getGroupNumber()) ? anchor.getGroupNumber() : null;
            }
        }
        return null;
    }

    /**
     * Re-runs the deterministic extraction checks so notes about the now-found questions disappear;
     * notes the checks didn't produce (e.g. a possible translation found while extracting) are kept.
     */
    private static String refreshedReviewNotes(ExtractionRecord record, List<ExtractedQuestion> before,
                                               List<ExtractedQuestion> after, boolean bilingual) {
        List<QuestionGroupRow> groups = record.getGroups().stream().map(PaperQcService::toGroupRow).toList();
        Set<String> oldDeterministic = new LinkedHashSet<>(deterministicNotes(before, groups, bilingual));
        List<String> notes = new ArrayList<>();
        if (record.getReviewNotes() != null) {
            for (String note : record.getReviewNotes().split("\n")) {
                if (!note.isBlank() && !oldDeterministic.contains(note)) {
                    notes.add(note);
                }
            }
        }
        notes.addAll(deterministicNotes(after, groups, bilingual));
        return notes.isEmpty() ? null : String.join("\n", notes);
    }

    private static List<String> deterministicNotes(List<ExtractedQuestion> questions, List<QuestionGroupRow> groups,
                                                   boolean bilingual) {
        List<QuestionRow> rows = questions.stream().map(PaperQcService::toRow).toList();
        List<String> notes = new ArrayList<>(ExtractionConsistencyCheck.check(rows, bilingual));
        notes.addAll(ExtractionConsistencyCheck.checkGroupHeadings(rows, groups));
        notes.addAll(ExtractionConsistencyCheck.checkUnderlining(rows));
        notes.addAll(ExtractionConsistencyCheck.checkNotation(rows));
        return notes;
    }

    static QuestionRow toRow(ExtractedQuestion question) {
        return new QuestionRow(
                question.getQuestionNumber(), question.getLanguage(), question.getQuestion(),
                question.getOptions(), question.getOptionLabels(), question.getCorrectAnswer(),
                question.getPageNumber(), null, null,
                question.getGroupNumber() == null ? null : "G" + question.getGroupNumber(), question.getLayout(),
                question.getPrintColumn());
    }

    private static QuestionGroupRow toGroupRow(ExtractedQuestionGroup group) {
        return new QuestionGroupRow("G" + group.getGroupNumber(), group.getKind(), group.getLanguage(),
                group.getHeading(), group.getPassageText(), group.getPageNumber(), null);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
