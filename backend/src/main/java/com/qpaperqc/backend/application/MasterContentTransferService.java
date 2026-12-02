package com.qpaperqc.backend.application;

import com.qpaperqc.backend.application.extraction.QuestionExtractionService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestionGroup;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractionRecord;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcRun;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentBatch;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentQuestionGroup;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PaperConfigMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ProgramMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptQcRunRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.MasterContentBatchRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.MasterContentQuestionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.PaperConfigMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ProgramMasterRepository;
import com.qpaperqc.backend.web.dto.MasterContentBatchResponse;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;

/**
 * The bridge between "extraction + QC" and the (not-yet-built) InDesign export/jumbling pipeline —
 * see the "Master Content bridge table" plan. Today's only writer is the manual "Transfer Data"
 * screen, which copies the current extraction as-is (every row {@code qcApplied = false}); once
 * the real per-question QC-correction workflow exists, it becomes the (only) other writer,
 * producing rows with {@code qcApplied = true}. The export/jumbling pipeline reads only from this
 * table, never from {@code ExtractedQuestion} directly, so it doesn't need to change when that
 * happens.
 */
@Service
public class MasterContentTransferService {

    private final ManuscriptProcessingTransactionRepository transactionRepository;
    private final QuestionExtractionService questionExtractionService;
    private final ManuscriptQcRunRepository qcRunRepository;
    private final MasterContentBatchRepository batchRepository;
    private final MasterContentQuestionRepository questionRepository;
    private final ProgramMasterRepository programMasterRepository;
    private final PaperConfigMasterRepository paperConfigMasterRepository;
    private final TransactionLogService transactionLogService;

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManager;

    public MasterContentTransferService(ManuscriptProcessingTransactionRepository transactionRepository,
                                         QuestionExtractionService questionExtractionService,
                                         ManuscriptQcRunRepository qcRunRepository,
                                         MasterContentBatchRepository batchRepository,
                                         MasterContentQuestionRepository questionRepository,
                                         ProgramMasterRepository programMasterRepository,
                                         PaperConfigMasterRepository paperConfigMasterRepository,
                                         TransactionLogService transactionLogService) {
        this.transactionRepository = transactionRepository;
        this.questionExtractionService = questionExtractionService;
        this.qcRunRepository = qcRunRepository;
        this.batchRepository = batchRepository;
        this.questionRepository = questionRepository;
        this.programMasterRepository = programMasterRepository;
        this.paperConfigMasterRepository = paperConfigMasterRepository;
        this.transactionLogService = transactionLogService;
    }

    @Transactional
    public MasterContentBatchResponse transfer(String transactionId, String actorUsername) {
        return transfer(transactionId, actorUsername, false);
    }

    /**
     * {@code automatic}: made by {@link AutoMasterTransferService} once Paper QC and Question QC are
     * complete — every row is then marked {@code qcApplied}, and the log says it was automatic.
     */
    @Transactional
    public MasterContentBatchResponse transfer(String transactionId, String actorUsername, boolean automatic) {
        ManuscriptProcessingTransaction transaction = transactionRepository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));
        if (!ManuscriptProcessingService.STATUS_PROCESSED.equals(transaction.getStatus())) {
            throw new IllegalStateException("Manuscript must be fully typed (PROCESSED) before transferring");
        }

        ExtractionRecord record = questionExtractionService.getLatestExtractionRecord(transactionId);
        if (record == null || record.getQuestions().isEmpty()) {
            throw new IllegalStateException("No extracted questions to transfer for: " + transactionId);
        }

        ManuscriptQcRun latestRun = qcRunRepository.findTopByTransactionIdOrderByExecutedAtDesc(transactionId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "No error-processing run found for this manuscript — run Error Processing with a Paper Config selected first"));
        if (latestRun.getPaperConfigId() == null) {
            throw new IllegalArgumentException(
                    "This manuscript's latest QC run has no Paper Config associated — run Error Processing with a Paper Config selected first");
        }

        MasterContentBatch batch = new MasterContentBatch();
        batch.setTransactionId(transactionId);
        batch.setProgramId(transaction.getProgramId());
        batch.setPaperConfigId(latestRun.getPaperConfigId());
        batch.setTransferredBy(actorUsername);

        for (ExtractedQuestion source : record.getQuestions()) {
            MasterContentQuestion copy = new MasterContentQuestion();
            copy.setSourceQuestionId(source.getId());
            copy.setSequenceIndex(source.getSequenceIndex());
            copy.setQuestionNumber(source.getQuestionNumber());
            copy.setLanguage(source.getLanguage());
            copy.setQuestion(source.getQuestion());
            copy.setCorrectAnswer(source.getCorrectAnswer());
            copy.setPageNumber(source.getPageNumber());
            copy.setImagePath(source.getImagePath());
            copy.setQcApplied(automatic);
            copy.setOptions(new ArrayList<>(source.getOptions()));
            copy.setOptionLabels(new ArrayList<>(source.getOptionLabels()));
            copy.setGroupNumber(source.getGroupNumber());
            copy.setLayout(source.getLayout());
            copy.setPrintColumn(source.getPrintColumn());
            batch.addQuestion(copy);
        }

        // Passage / shared-figure groups travel with their questions, so typesetting and jumbling
        // can keep each group together.
        for (ExtractedQuestionGroup source : record.getGroups()) {
            MasterContentQuestionGroup copy = new MasterContentQuestionGroup();
            copy.setGroupNumber(source.getGroupNumber());
            copy.setLanguage(source.getLanguage());
            copy.setKind(source.getKind());
            copy.setHeading(source.getHeading());
            copy.setPassageText(source.getPassageText());
            copy.setPageNumber(source.getPageNumber());
            copy.setImagePath(source.getImagePath());
            batch.addGroup(copy);
        }

        // created_at-style DB-generated timestamp — saveAndFlush() + refresh() forces a real
        // re-read rather than returning the in-memory entity with a null transferredAt.
        MasterContentBatch saved = batchRepository.saveAndFlush(batch);
        entityManager.refresh(saved);

        Map<String, Object> details = new LinkedHashMap<>();
        details.put("transactionId", transactionId);
        details.put("paperConfigId", latestRun.getPaperConfigId());
        details.put("questionCount", saved.getQuestions().size());
        if (automatic) {
            details.put("automatic", "Paper QC and Question QC complete");
        }
        transactionLogService.record("MasterContentTransfer", saved.getId(), "ADD", null, details, actorUsername);

        return toResponse(saved);
    }

    public Optional<MasterContentBatchResponse> getLatestBatch(String transactionId) {
        return batchRepository.findTopByTransactionIdOrderByTransferredAtDesc(transactionId)
                .map(this::toResponse);
    }

    private MasterContentBatchResponse toResponse(MasterContentBatch batch) {
        String programName = programMasterRepository.findById(batch.getProgramId())
                .map(ProgramMaster::getProgramName)
                .orElse(null);
        PaperConfigMaster paperConfig = paperConfigMasterRepository.findById(batch.getPaperConfigId()).orElse(null);
        long questionCount = questionRepository.countByBatchId(batch.getId());

        return new MasterContentBatchResponse(
                batch.getId(),
                batch.getTransactionId(),
                batch.getProgramId(),
                programName,
                batch.getPaperConfigId(),
                paperConfig != null ? paperConfig.getCode() : null,
                paperConfig != null ? paperConfig.getPaperType() : null,
                questionCount,
                batch.getTransferredAt(),
                batch.getTransferredBy());
    }
}
