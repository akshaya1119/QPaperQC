package com.qpaperqc.backend.application;

import com.qpaperqc.backend.application.ai.AiUsageContext;
import com.qpaperqc.backend.application.extraction.QuestionExtractionService;
import com.qpaperqc.backend.application.qc.DetectedQcError;
import com.qpaperqc.backend.application.qc.GeminiQcClient;
import com.qpaperqc.backend.application.qc.QcProcessingContext;
import com.qpaperqc.backend.application.qc.QcRuleProcessor;
import com.qpaperqc.backend.application.qc.QcRuleProcessorRegistry;
import com.qpaperqc.backend.application.qc.QcRunProgress;
import com.qpaperqc.backend.application.qc.QcRunProgressStore;
import com.qpaperqc.backend.application.qc.SubjectMatchProcessor;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ErrorRuleMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractionRecord;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.GroupMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcError;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcRun;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcRunRule;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PaperConfigMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ProgramMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.SeverityMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.SubjectMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ErrorRuleMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ExtractedQuestionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.GroupMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcErrorRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcRunRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcRunRuleRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.PaperConfigMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ProgramMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.SeverityMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.SubjectMasterRepository;
import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import com.qpaperqc.backend.web.dto.QcRunRequest;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * The write path for Error Processing (Error Rule Master plan, piece 2+3): pick a PROCESSED
 * manuscript, pick catalog rules, persist a run. See {@link QcRuleProcessorRegistry} for how a
 * rule gets (or doesn't yet get) real detection logic.
 */
@Service
public class ManuscriptQcService {

    private static final Logger log = LoggerFactory.getLogger(ManuscriptQcService.class);

    private final ManuscriptProcessingTransactionRepository transactionRepository;
    private final ProgramMasterRepository programMasterRepository;
    private final GroupMasterRepository groupMasterRepository;
    private final ErrorRuleMasterRepository errorRuleMasterRepository;
    private final SeverityMasterRepository severityMasterRepository;
    private final SubjectMasterRepository subjectMasterRepository;
    private final PaperConfigMasterRepository paperConfigMasterRepository;
    private final QuestionExtractionService questionExtractionService;
    private final QcRuleProcessorRegistry processorRegistry;
    private final ManuscriptQcRunRepository runRepository;
    private final ManuscriptQcRunRuleRepository runRuleRepository;
    private final ManuscriptQcErrorRepository errorRepository;
    private final TransactionLogService transactionLogService;
    private final QcRunProgressStore progressStore;
    private final ExtractedQuestionRepository questionRepository;

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManager;

    public ManuscriptQcService(ManuscriptProcessingTransactionRepository transactionRepository,
                                ProgramMasterRepository programMasterRepository,
                                GroupMasterRepository groupMasterRepository,
                                ErrorRuleMasterRepository errorRuleMasterRepository,
                                SeverityMasterRepository severityMasterRepository,
                                SubjectMasterRepository subjectMasterRepository,
                                PaperConfigMasterRepository paperConfigMasterRepository,
                                QuestionExtractionService questionExtractionService,
                                QcRuleProcessorRegistry processorRegistry,
                                ManuscriptQcRunRepository runRepository,
                                ManuscriptQcRunRuleRepository runRuleRepository,
                                ManuscriptQcErrorRepository errorRepository,
                                TransactionLogService transactionLogService,
                                QcRunProgressStore progressStore,
                                ExtractedQuestionRepository questionRepository) {
        this.transactionRepository = transactionRepository;
        this.programMasterRepository = programMasterRepository;
        this.groupMasterRepository = groupMasterRepository;
        this.errorRuleMasterRepository = errorRuleMasterRepository;
        this.severityMasterRepository = severityMasterRepository;
        this.subjectMasterRepository = subjectMasterRepository;
        this.paperConfigMasterRepository = paperConfigMasterRepository;
        this.questionExtractionService = questionExtractionService;
        this.processorRegistry = processorRegistry;
        this.runRepository = runRepository;
        this.runRuleRepository = runRuleRepository;
        this.errorRepository = errorRepository;
        this.transactionLogService = transactionLogService;
        this.progressStore = progressStore;
        this.questionRepository = questionRepository;
    }

    public List<ManuscriptProcessingTransaction> findEligible() {
        return transactionRepository.findByStatusOrderByCreatedAtDesc(
                ManuscriptProcessingService.STATUS_PROCESSED);
    }

    public int countTotalErrorRules() {
        return (int) errorRuleMasterRepository.count();
    }

    public Map<String, Integer> getRulesCheckedCountsByTransaction() {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ManuscriptQcRunRuleRepository.TransactionRuleCount row : runRuleRepository.countDistinctRulesPerTransaction()) {
            counts.put(row.getTransactionId(), row.getRulesChecked() == null ? 0 : row.getRulesChecked().intValue());
        }
        return counts;
    }

    /** Error QC screen's manuscript picker — Program/Subject/Code/Manuscript Name, only manuscripts
     * that actually have at least one QC run (nothing to review otherwise). */
    public List<ManuscriptProcessingTransaction> findEligibleForReview(UUID programId, UUID subjectId,
                                                                        String code, String fileName) {
        return transactionRepository.findEligibleForReview(programId, subjectId,
                blankToNull(code), blankToNull(fileName));
    }

    private String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value;
    }

    public String resolveGroupName(ManuscriptProcessingTransaction transaction) {
        return programMasterRepository.findById(transaction.getProgramId())
                .flatMap(program -> groupMasterRepository.findById(program.getGroupId()))
                .map(GroupMaster::getGroupName)
                .orElse(null);
    }

    public static final String VERDICT_PASS = "PASS";
    public static final String VERDICT_FAIL = "FAIL";
    public static final String VERDICT_NOT_AUTOMATED = "NOT_AUTOMATED";

    /**
     * Synchronous half: validates preconditions, creates the (empty-so-far) run row, and seeds the
     * progress tracker — fast, so the Error Processing screen's "Run Error Check" button returns
     * immediately instead of blocking for however long the LLM-based rules take. The caller
     * (controller) triggers {@link #runInBackground} right after this returns, mirroring how
     * {@code QuestionExtractionService.extractAsync} is kicked off from outside the service that
     * owns the synchronous half — {@code @Async} is silently ignored on a self-invoked call.
     */
    @Transactional
    public ManuscriptQcRun startRun(String transactionId, UUID paperConfigId,
                                     List<QcRunRequest.RuleSelection> ruleSelections, String actorUsername) {
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));
        if (!ManuscriptProcessingService.STATUS_PROCESSED.equals(transaction.getStatus())) {
            throw new IllegalStateException("Manuscript must be fully typed (PROCESSED) before running error checks");
        }
        if (paperConfigId != null && !paperConfigMasterRepository.existsById(paperConfigId)) {
            throw new IllegalArgumentException("Paper config not found: " + paperConfigId);
        }

        requireParametersPresent(ruleSelections);
        requireRulesApplicable(transaction, ruleSelections);

        ManuscriptQcRun run = new ManuscriptQcRun();
        run.setTransactionId(transactionId);
        run.setPaperConfigId(paperConfigId);
        run.setExecutedBy(actorUsername);
        ManuscriptQcRun savedRun = runRepository.saveAndFlush(run);
        entityManager.refresh(savedRun);

        List<String> ruleNames = ruleSelections.stream()
                .map(selection -> errorRuleMasterRepository.findById(selection.ruleId())
                        .orElseThrow(() -> new NoSuchElementException("Error rule not found: " + selection.ruleId()))
                        .getRuleName())
                .toList();
        progressStore.start(savedRun.getRunId(), ruleNames);

        return savedRun;
    }

    /**
     * Asynchronous half: runs every selected rule, persisting each rule's verdict and errors as it
     * finishes rather than in one large spanning transaction — each repository {@code save()} is
     * already individually transactional, and holding one open transaction/connection for however
     * long several sequential Gemini calls take would risk exhausting the connection pool for no
     * benefit (partial results appearing progressively is fine here, not a correctness concern).
     *
     * <p>{@code tenantId} must be captured on the caller's request thread — this runs on a pooled
     * background thread where the request's {@code TenantContext} ThreadLocal is not present.
     */
    @Async("taskExecutor")
    public void runInBackground(String transactionId, UUID tenantId, UUID runId,
                                 List<QcRunRequest.RuleSelection> ruleSelections, String actorUsername) {
        TenantContext.set(tenantId);
        MDC.put(AiUsageContext.MDC_TRANSACTION, transactionId);
        try {
            doRun(transactionId, runId, ruleSelections, actorUsername);
            progressStore.completed(runId);
        } catch (Exception e) {
            log.error("QC run {} on transaction {} failed", runId, transactionId, e);
            progressStore.failed(runId, e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
        } finally {
            MDC.remove(GeminiQcClient.MDC_RULE);
            MDC.remove(GeminiQcClient.MDC_LANGUAGE);
            MDC.remove(AiUsageContext.MDC_TRANSACTION);
            TenantContext.clear();
        }
    }

    private void doRun(String transactionId, UUID runId, List<QcRunRequest.RuleSelection> ruleSelections,
                        String actorUsername) {
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));

        ExtractionRecord record = questionExtractionService.getLatestExtractionRecord(transactionId);
        List<ExtractedQuestion> questions = record != null ? record.getQuestions() : List.of();

        String subjectName = subjectMasterRepository.findById(transaction.getSubjectId())
                .map(SubjectMaster::getSubjectName)
                .orElse(null);
        PaperConfigMaster paperConfig = runRepository.findById(runId)
                .map(ManuscriptQcRun::getPaperConfigId)
                .flatMap(paperConfigMasterRepository::findById)
                .orElse(null);
        QcProcessingContext context = new QcProcessingContext(transactionId, runId, subjectName, actorUsername,
                transaction.getLanguage(), paperConfig, progressStore, new LinkedHashSet<>(),
                record != null ? record.getGroups() : List.of());

        for (QcRunRequest.RuleSelection selection : ruleSelections) {
            ErrorRuleMaster rule = errorRuleMasterRepository.findById(selection.ruleId())
                    .orElseThrow(() -> new NoSuchElementException("Error rule not found: " + selection.ruleId()));
            progressStore.ruleStarted(runId, rule.getRuleName());
            long ruleStartNanos = System.nanoTime();
            context.checkedLanguages().clear();
            MDC.put(GeminiQcClient.MDC_RULE, rule.getRuleName());
            MDC.remove(GeminiQcClient.MDC_LANGUAGE);

            Optional<QcRuleProcessor> processor = processorRegistry.find(rule.getRuleName());

            ManuscriptQcRunRule runRule = new ManuscriptQcRunRule();
            runRule.setRunId(runId);
            runRule.setRuleId(selection.ruleId());
            runRule.setRuleName(rule.getRuleName());
            runRule.setParameter(selection.parameter());
            runRule.setVisual(selection.visual());

            if (processor.isEmpty()) {
                runRule.setVerdict(VERDICT_NOT_AUTOMATED);
                runRule.setDurationMs(elapsedMs(ruleStartNanos));
                runRuleRepository.save(runRule);
                progressStore.ruleCompleted(runId, rule.getRuleName(), 0);
                continue;
            }

            List<DetectedQcError> detected = processor.get().process(questions, selection.parameter(), context, selection.visual());
            runRule.setVerdict(detected.isEmpty() ? VERDICT_PASS : VERDICT_FAIL);
            runRule.setDurationMs(elapsedMs(ruleStartNanos));
            runRule.setLanguagesChecked(context.checkedLanguages().isEmpty()
                    ? null : String.join(",", context.checkedLanguages()));
            logRuleSummary(runId, rule.getRuleName(), questions, context.checkedLanguages(), detected,
                    runRule.getDurationMs());
            runRuleRepository.save(runRule);

            saveErrors(transactionId, runId, selection.ruleId(), rule, detected);

            progressStore.ruleCompleted(runId, rule.getRuleName(), detected.size());
        }

        runRepository.findById(runId).ifPresent(run -> {
            run.setCompletedAt(OffsetDateTime.now());
            runRepository.save(run);
        });

        // transaction_logs.change_type is constrained to ADD/EDIT/DELETE — a QC run is logged as
        // ADD (a new run record), not a made-up "RUN" value.
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("runId", runId);
        details.put("rules", ruleSelections);
        transactionLogService.record("ManuscriptQc", runId, "ADD", null, details, actorUsername);
    }

    /** Saves a rule's errors under {@code runId}, each with the rule's severity (see the note inside). */
    private void saveErrors(String transactionId, UUID runId, UUID ruleId, ErrorRuleMaster rule, List<DetectedQcError> detected) {
        // Severity is a property of the rule itself (an Administrator sets it once on the
        // catalog entry), not something each processor decides per violation — every error
        // this rule produces inherits it. A rule with no severity assigned falls back to
        // "Unspecified" rather than leaving the NOT NULL column with a made-up value.
        Optional<SeverityMaster> ruleSeverity = Optional.ofNullable(rule.getSeverityId())
                .flatMap(severityMasterRepository::findById);
        String severityName = ruleSeverity.map(SeverityMaster::getSeverityName).orElse("Unspecified");
        // A "lower severity" error (e.g. a Probable Duplicate) takes the next rank down, if any.
        String lowerSeverityName = ruleSeverity
                .flatMap(s -> severityMasterRepository.findAllOrderByRank().stream()
                        .filter(o -> o.getRank() < s.getRank())
                        .max(java.util.Comparator.comparingInt(SeverityMaster::getRank)))
                .map(SeverityMaster::getSeverityName)
                .orElse(severityName);

        for (DetectedQcError d : detected) {
            ManuscriptQcError error = new ManuscriptQcError();
            error.setRunId(runId);
            error.setTransactionId(transactionId);
            error.setRuleId(ruleId);
            error.setRuleName(rule.getRuleName());
            error.setQuestionNumber(d.questionNumber());
            error.setQuestionId(d.questionId());
            error.setRelatedQuestionId(d.relatedQuestionId());
            error.setLanguage(d.language());
            error.setCategory(d.category());
            error.setSeverity(d.lowerSeverity() ? lowerSeverityName : severityName);
            error.setDetectedText(d.detectedText());
            error.setSuggestedCorrection(d.suggestedCorrection());
            error.setDescription(d.description());
            error.setExpectedValue(d.expectedValue());
            error.setActualValue(d.actualValue());
            error.setStatus("OPEN");
            errorRepository.save(error);
        }
    }

    /**
     * Rules that judge the paper as a whole — an edit inside one question doesn't change them, and run
     * on a few questions they would report false gaps. The re-check of edited questions skips them.
     */
    static final Set<String> WHOLE_PAPER_RULES = Set.of("Number of Questions", "Sequential Question Numbers",
            "Question Number starts with", "Paper Type", "Duplicate question");

    /** Each question rule's current result (the run it last ran in), for the re-check of edited questions. */
    private List<ManuscriptQcRunRule> recheckableRules(UUID latestRunId) {
        return runRuleRepository.findCurrentAsOfRun(latestRunId).stream()
                .filter(rr -> !WHOLE_PAPER_RULES.contains(rr.getRuleName()))
                .filter(rr -> processorRegistry.find(rr.getRuleName()).isPresent())
                .toList();
    }

    /**
     * Questions whose text was changed in Question QC after the error check last ran its question
     * rules — offered for a re-check when Question QC is otherwise complete.
     */
    @Transactional(readOnly = true)
    public List<ExtractedQuestion> editedSinceChecked(String transactionId) {
        Optional<ManuscriptQcRun> latest = findLatestRun(transactionId);
        ExtractionRecord record = questionExtractionService.getLatestExtractionRecord(transactionId);
        if (latest.isEmpty() || record == null) {
            return List.of();
        }
        OffsetDateTime checked = recheckableRules(latest.get().getRunId()).stream()
                .map(rr -> runRepository.findById(rr.getRunId()).map(ManuscriptQcRun::getExecutedAt).orElse(null))
                .filter(java.util.Objects::nonNull)
                .min(java.util.Comparator.naturalOrder())
                .orElse(null);
        if (checked == null) {
            return List.of();
        }
        return record.getQuestions().stream()
                .filter(q -> q.getQuestionQcEditedAt() != null && q.getQuestionQcEditedAt().isAfter(checked))
                .toList();
    }

    public record Recheck(UUID progressId, int questions) {
    }

    /** Starts Question QC's "Re-check edited questions"; the work runs in {@link #recheckEditedInBackground}. */
    public Recheck startRecheck(String transactionId) {
        List<ExtractedQuestion> edited = editedSinceChecked(transactionId);
        if (edited.isEmpty()) {
            throw new IllegalStateException("No question has been edited in Question QC since the last error check.");
        }
        ManuscriptQcRun latest = findLatestRun(transactionId).orElseThrow();
        UUID progressId = UUID.randomUUID();
        progressStore.start(progressId, recheckableRules(latest.getRunId()).stream().map(ManuscriptQcRunRule::getRuleName).toList());
        return new Recheck(progressId, edited.size());
    }

    /**
     * Runs each question rule again on just the edited questions and adds any new errors to the run
     * that rule's current results come from — so every error already reviewed keeps its decision, and
     * the new ones appear in Question QC beside them. {@code progressId} is polled like a run's progress.
     */
    @Async("taskExecutor")
    public void recheckEditedInBackground(String transactionId, UUID tenantId, UUID progressId, String actorUsername) {
        TenantContext.set(tenantId);
        MDC.put(AiUsageContext.MDC_TRANSACTION, transactionId);
        try {
            doRecheck(transactionId, progressId, actorUsername);
            progressStore.completed(progressId);
        } catch (Exception e) {
            log.error("Re-check of edited questions on transaction {} failed", transactionId, e);
            progressStore.failed(progressId, e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
        } finally {
            MDC.remove(GeminiQcClient.MDC_RULE);
            MDC.remove(GeminiQcClient.MDC_LANGUAGE);
            MDC.remove(AiUsageContext.MDC_TRANSACTION);
            TenantContext.clear();
        }
    }

    private void doRecheck(String transactionId, UUID progressId, String actorUsername) {
        OffsetDateTime started = OffsetDateTime.now();
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));
        ExtractionRecord record = questionExtractionService.getLatestExtractionRecord(transactionId);
        ManuscriptQcRun latest = findLatestRun(transactionId).orElseThrow();
        List<ExtractedQuestion> edited = editedSinceChecked(transactionId);
        String subjectName = subjectMasterRepository.findById(transaction.getSubjectId())
                .map(SubjectMaster::getSubjectName)
                .orElse(null);
        PaperConfigMaster paperConfig = Optional.ofNullable(latest.getPaperConfigId())
                .flatMap(paperConfigMasterRepository::findById)
                .orElse(null);
        QcProcessingContext context = new QcProcessingContext(transactionId, progressId, subjectName, actorUsername,
                transaction.getLanguage(), paperConfig, progressStore, new LinkedHashSet<>(),
                record != null ? record.getGroups() : List.of());

        int found = 0;
        for (ManuscriptQcRunRule current : recheckableRules(latest.getRunId())) {
            progressStore.ruleStarted(progressId, current.getRuleName());
            context.checkedLanguages().clear();
            MDC.put(GeminiQcClient.MDC_RULE, current.getRuleName());
            MDC.remove(GeminiQcClient.MDC_LANGUAGE);
            Optional<ErrorRuleMaster> rule = errorRuleMasterRepository.findById(current.getRuleId());
            Optional<QcRuleProcessor> processor = processorRegistry.find(current.getRuleName());
            if (rule.isEmpty() || processor.isEmpty()) {
                progressStore.ruleCompleted(progressId, current.getRuleName(), 0);
                continue;
            }
            List<DetectedQcError> detected = processor.get().process(edited, current.getParameter(), context, current.isVisual());
            saveErrors(transactionId, current.getRunId(), current.getRuleId(), rule.get(), detected);
            found += detected.size();
            progressStore.ruleCompleted(progressId, current.getRuleName(), detected.size());
        }

        // Re-checked — no longer offered. An edit made while this ran stays offered.
        for (ExtractedQuestion question : edited) {
            questionRepository.findById(question.getId()).ifPresent(q -> {
                if (q.getQuestionQcEditedAt() != null && !q.getQuestionQcEditedAt().isAfter(started)) {
                    q.setQuestionQcEditedAt(null);
                    questionRepository.save(q);
                }
            });
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("questions", edited.stream().map(q -> "Q" + q.getQuestionNumber() + " " + q.getLanguage()).toList());
        details.put("newErrors", found);
        transactionLogService.record("QuestionQcRecheck", transactionId, "ADD", null, details, actorUsername);
    }

    /** Question QC's "I am confident — finish": the edited questions are not re-checked; recorded for audit. */
    @Transactional
    public void finishWithoutRecheck(String transactionId, String actorUsername) {
        List<ExtractedQuestion> edited = editedSinceChecked(transactionId);
        for (ExtractedQuestion question : edited) {
            questionRepository.findById(question.getId()).ifPresent(q -> {
                q.setQuestionQcEditedAt(null);
                questionRepository.save(q);
            });
        }
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("choice", "CONFIDENT — finished without re-checking the edited questions");
        details.put("questions", edited.stream().map(q -> "Q" + q.getQuestionNumber() + " " + q.getLanguage()).toList());
        transactionLogService.record("QuestionQcFinish", transactionId, "ADD", null, details, actorUsername);
    }

    /**
     * One audit line per rule — per language it examined: how many questions that language has and
     * how many errors were found in it, so "checked, nothing found" is distinguishable in the logs
     * from "never checked". Errors with no language (document-level) are counted separately.
     */
    private void logRuleSummary(UUID runId, String ruleName, List<ExtractedQuestion> questions,
                                Set<String> checkedLanguages, List<DetectedQcError> detected, Long durationMs) {
        Map<String, Long> questionsPerLanguage = questions.stream().collect(Collectors.groupingBy(
                q -> q.getLanguage() != null ? q.getLanguage() : "UNSPECIFIED", Collectors.counting()));
        Map<String, Long> errorsPerLanguage = detected.stream().filter(d -> d.language() != null)
                .collect(Collectors.groupingBy(DetectedQcError::language, Collectors.counting()));
        String perLanguage = checkedLanguages.stream()
                .map(lang -> lang + " (" + questionsPerLanguage.getOrDefault(lang, 0L) + " questions, "
                        + errorsPerLanguage.getOrDefault(lang, 0L) + " errors)")
                .collect(Collectors.joining(", "));
        long documentLevel = detected.stream().filter(d -> d.language() == null).count();
        log.info("QC rule done: run={}, rule='{}', durationMs={}, checked=[{}], documentLevelErrors={}, totalErrors={}",
                runId, ruleName, durationMs, perLanguage.isEmpty() ? "none reported" : perLanguage,
                documentLevel, detected.size());
    }

    private static long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    public Optional<QcRunProgress> getProgress(UUID runId) {
        return progressStore.get(runId);
    }

    /** "Relevant Questions" has nothing to judge against on a paper whose subject is "Multiple" —
     * the screen greys it out; this refuses it for any other caller too. */
    private void requireRulesApplicable(ManuscriptProcessingTransaction transaction,
                                        List<QcRunRequest.RuleSelection> ruleSelections) {
        String subjectName = subjectMasterRepository.findById(transaction.getSubjectId())
                .map(SubjectMaster::getSubjectName)
                .orElse(null);
        if (SubjectMatchProcessor.appliesToSubject(subjectName)) {
            return;
        }
        for (QcRunRequest.RuleSelection selection : ruleSelections) {
            errorRuleMasterRepository.findById(selection.ruleId())
                    .filter(rule -> SubjectMatchProcessor.RULE_NAME.equals(rule.getRuleName()))
                    .ifPresent(rule -> {
                        throw new IllegalArgumentException("\"" + rule.getRuleName()
                                + "\" can't be run on a manuscript whose subject is \"" + subjectName + "\".");
                    });
        }
    }

    /**
     * Checked before a run is created at all — if any selected rule with a registered processor
     * declares {@link QcRuleProcessor#requiresParameter()} true and the operator left it blank,
     * the whole request is rejected (naming every such rule, not just the first one found) rather
     * than letting each rule fail individually mid-run.
     */
    private void requireParametersPresent(List<QcRunRequest.RuleSelection> ruleSelections) {
        List<String> missingParameterRuleNames = new java.util.ArrayList<>();
        for (QcRunRequest.RuleSelection selection : ruleSelections) {
            if (selection.parameter() != null) {
                continue;
            }
            ErrorRuleMaster rule = errorRuleMasterRepository.findById(selection.ruleId())
                    .orElseThrow(() -> new NoSuchElementException("Error rule not found: " + selection.ruleId()));
            processorRegistry.find(rule.getRuleName())
                    .filter(QcRuleProcessor::requiresParameter)
                    .ifPresent(p -> missingParameterRuleNames.add(rule.getRuleName()));
        }
        if (!missingParameterRuleNames.isEmpty()) {
            throw new IllegalArgumentException(
                    "Parameter required for: " + String.join(", ", missingParameterRuleNames));
        }
    }

    public Optional<ManuscriptQcRun> findLatestRun(String transactionId) {
        return runRepository.findTopByTransactionIdOrderByExecutedAtDesc(transactionId);
    }

    public ManuscriptQcRun getRun(UUID runId) {
        return runRepository.findById(runId)
                .orElseThrow(() -> new NoSuchElementException("QC run not found: " + runId));
    }

    public List<ManuscriptQcRunRule> findRunRules(UUID runId) {
        return runRuleRepository.findCurrentAsOfRun(runId);
    }

    public List<ManuscriptQcError> findRunErrors(UUID runId) {
        return errorRepository.findCurrentAsOfRun(runId);
    }

    /** Open → In review → Fixed; or Not an error for a false alarm (closed without a correction). */
    public static final java.util.Set<String> REVIEW_STATUSES = java.util.Set.of("OPEN", "IN_REVIEW", "FIXED", "NOT_AN_ERROR");

    /** Fixed or dismissed as a false alarm — nothing left to do for this error. */
    public static boolean isClosed(String status) {
        return "FIXED".equals(status) || "NOT_AN_ERROR".equals(status);
    }

    /** Error QC screen's correction action — updates status and/or the suggested correction text.
     * Stamps resolved_by/resolved_at whenever the error is closed — FIXED, or NOT_AN_ERROR for a
     * false alarm. */
    @Transactional
    public ManuscriptQcError updateError(UUID errorId, String status, String suggestedCorrection, String actorUsername) {
        ManuscriptQcError error = errorRepository.findById(errorId)
                .orElseThrow(() -> new NoSuchElementException("QC error not found: " + errorId));

        Map<String, Object> before = new LinkedHashMap<>();
        before.put("status", error.getStatus());
        if (suggestedCorrection != null) {
            before.put("suggestedCorrection", error.getSuggestedCorrection());
        }

        if (status != null) {
            if (!REVIEW_STATUSES.contains(status)) {
                throw new IllegalArgumentException("Unknown status: " + status);
            }
            error.setStatus(status);
            if (isClosed(status)) {
                error.setResolvedBy(actorUsername);
                error.setResolvedAt(OffsetDateTime.now());
            } else {
                error.setResolvedBy(null);
                error.setResolvedAt(null);
            }
        }
        if (suggestedCorrection != null) {
            error.setSuggestedCorrection(suggestedCorrection);
        }

        ManuscriptQcError saved = errorRepository.save(error);
        // The correction is logged too, so Question QC's history shows edits as well as status changes.
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("status", saved.getStatus());
        if (suggestedCorrection != null) {
            after.put("suggestedCorrection", saved.getSuggestedCorrection());
        }
        transactionLogService.record("ManuscriptQcError", saved.getErrorId(), "EDIT", before, after, actorUsername);
        return saved;
    }
}
