package com.qpaperqc.backend.application;

import com.qpaperqc.backend.application.extraction.PaperLanguage;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ProgramMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.SubjectMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ProgramMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.SubjectMasterRepository;
import com.qpaperqc.backend.infrastructure.storage.FileStorageService;
import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;

/**
 * Backs the three-step manuscript flow: Receiving Manuscript (persist only, no extraction),
 * Defining Priority (Administrator re-ranks the pending queue), and Digital Typing (an Operator
 * claims the next file and the existing extraction pipeline runs). Every step is logged via
 * {@link TransactionLogService}, same mechanism as every other master mutation in this codebase.
 */
@Service
public class ManuscriptProcessingService {

    public static final String STATUS_PENDING_PROCESSING = "PENDING_PROCESSING";
    public static final String STATUS_UNDER_PROCESSING = "UNDER_PROCESSING";
    public static final String STATUS_PROCESSED = "PROCESSED";
    public static final String STATUS_FAILED = "FAILED";

    private static final Set<String> ALLOWED_FILE_TYPES = Set.of(
            "application/pdf", "image/jpeg", "image/png", "image/tiff", "image/gif", "image/webp");
    private static final DateTimeFormatter ID_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final String ID_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"; // no 0/O/1/I ambiguity
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ManuscriptProcessingTransactionRepository repository;
    private final ProgramMasterRepository programMasterRepository;
    private final SubjectMasterRepository subjectMasterRepository;
    private final FileStorageService fileStorageService;
    private final TransactionLogService transactionLogService;

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManager;

    public ManuscriptProcessingService(ManuscriptProcessingTransactionRepository repository,
                                        ProgramMasterRepository programMasterRepository,
                                        SubjectMasterRepository subjectMasterRepository,
                                        FileStorageService fileStorageService,
                                        TransactionLogService transactionLogService) {
        this.repository = repository;
        this.programMasterRepository = programMasterRepository;
        this.subjectMasterRepository = subjectMasterRepository;
        this.fileStorageService = fileStorageService;
        this.transactionLogService = transactionLogService;
    }

    /** Step 1 (Receiving Manuscript), internal UI path — programId/subjectId are already resolved UUIDs. */
    @Transactional
    public ManuscriptProcessingTransaction create(UUID programId, UUID subjectId, String code,
                                                    LocalDate processingDate, String language, String field1,
                                                    String field2, String field3, String field4, String field5,
                                                    boolean imageCaptureEnabled, boolean sectionedPaper,
                                                    MultipartFile file, String uploadedByUsername) {
        if (!programMasterRepository.existsById(programId)) {
            throw new IllegalArgumentException("Program not found: " + programId);
        }
        if (!subjectMasterRepository.existsById(subjectId)) {
            throw new IllegalArgumentException("Subject not found: " + subjectId);
        }
        return persistNewTransaction(programId, subjectId, code, processingDate, language, field1, field2, field3,
                field4, field5, imageCaptureEnabled, sectionedPaper, file, uploadedByUsername);
    }

    /**
     * Step 1 (Receiving Manuscript), external integration path — an external system won't know
     * our internal program/subject UUIDs, so it identifies both by their human-readable name
     * instead (program by code, subject by exact name match against the Subject Master).
     */
    @Transactional
    public ManuscriptProcessingTransaction receiveViaIntegration(String programCode, String subject, String code,
                                                                   LocalDate processingDate, String language,
                                                                   String field1, String field2, String field3,
                                                                   String field4, String field5, boolean sectionedPaper,
                                                                   MultipartFile file) {
        ProgramMaster program = programMasterRepository.findByProgramCode(programCode)
                .orElseThrow(() -> new IllegalArgumentException("Program not found for code: " + programCode));
        SubjectMaster subjectMaster = subjectMasterRepository.findBySubjectNameIgnoreCase(subject)
                .orElseThrow(() -> new IllegalArgumentException("Subject not found: " + subject));
        return persistNewTransaction(program.getProgramId(), subjectMaster.getSubjectId(), code, processingDate,
                language, field1, field2, field3, field4, field5, false, sectionedPaper, file, "API Integration");
    }

    private ManuscriptProcessingTransaction persistNewTransaction(UUID programId, UUID subjectId, String code,
            LocalDate processingDate, String language, String field1, String field2, String field3, String field4,
            String field5, boolean imageCaptureEnabled, boolean sectionedPaper, MultipartFile file,
            String uploadedByUsername) {
        requireValidFile(file);

        String transactionId = generateTransactionId(processingDate);

        FileStorageService.StoredFile stored = fileStorageService.store(
                file, "manuscripts/" + TenantContext.get() + "/" + transactionId);

        ManuscriptProcessingTransaction transaction = new ManuscriptProcessingTransaction();
        transaction.setTransactionId(transactionId);
        transaction.setProgramId(programId);
        transaction.setSubjectId(subjectId);
        transaction.setCode(code);
        transaction.setProcessingDate(processingDate);
        transaction.setLanguage(PaperLanguage.fromValueOrDefault(language).name());
        transaction.setImageCaptureEnabled(imageCaptureEnabled);
        transaction.setSectionedPaper(sectionedPaper);
        transaction.setField1(blankToNull(field1));
        transaction.setField2(blankToNull(field2));
        transaction.setField3(blankToNull(field3));
        transaction.setField4(blankToNull(field4));
        transaction.setField5(blankToNull(field5));
        transaction.setFilePath(stored.relativePath());
        transaction.setFileContentType(stored.contentType());
        transaction.setOriginalFileName(file.getOriginalFilename());
        transaction.setStatus(STATUS_PENDING_PROCESSING);
        transaction.setPriority(100);
        transaction.setUploadedBy(uploadedByUsername);
        transaction.setUpdatedAt(OffsetDateTime.now());

        // created_at is DB-generated (not insertable), so saveAndFlush() + refresh() forces a
        // real re-read of the row rather than returning the in-memory entity with a null value.
        ManuscriptProcessingTransaction saved = repository.saveAndFlush(transaction);
        entityManager.refresh(saved);

        transactionLogService.record("Manuscript", saved.getTransactionId(), "ADD", null, snapshot(saved),
                uploadedByUsername);
        return saved;
    }

    public List<ManuscriptProcessingTransaction> search(String uploadedBy, OffsetDateTime fromDate,
                                                          OffsetDateTime toDate, String fileName, String code) {
        return search(uploadedBy, fromDate, toDate, fileName, code, null, null, null);
    }

    /** Reports "Manuscript Status" screen — adds processed-by/processed-date-range filters. */
    public List<ManuscriptProcessingTransaction> search(String uploadedBy, OffsetDateTime fromDate,
                                                          OffsetDateTime toDate, String fileName, String code,
                                                          String processedBy, OffsetDateTime processedFromDate,
                                                          OffsetDateTime processedToDate) {
        return repository.search(blankToNull(uploadedBy), fromDate, toDate, blankToNull(fileName), blankToNull(code),
                blankToNull(processedBy), processedFromDate, processedToDate);
    }

    /** Step 3 (Digital Typing) queue — always pending manuscripts, priority-ordered. */
    public List<ManuscriptProcessingTransaction> findPendingQueue() {
        return repository.findPendingQueue();
    }

    /** Step 2 (Defining Priority) — only meaningful while a manuscript hasn't been claimed yet. */
    @Transactional
    public ManuscriptProcessingTransaction updatePriority(String transactionId, int priority, String actorUsername) {
        ManuscriptProcessingTransaction transaction = repository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));

        if (!STATUS_PENDING_PROCESSING.equals(transaction.getStatus())) {
            throw new IllegalStateException(
                    "Cannot change priority once a manuscript is no longer pending (current status: "
                            + transaction.getStatus() + ")");
        }

        Map<String, Object> before = snapshot(transaction);
        transaction.setPriority(priority);
        transaction.setPrioritizedBy(actorUsername);
        transaction.setPrioritizedAt(OffsetDateTime.now());
        ManuscriptProcessingTransaction saved = repository.save(transaction);

        transactionLogService.record("Manuscript", saved.getTransactionId(), "EDIT", before, snapshot(saved),
                actorUsername);
        return saved;
    }

    /**
     * Step 3 (Digital Typing) claim — the 409-on-wrong-status check is what stops two Operators
     * from claiming the same file: whichever request's transaction commits first wins, the second
     * sees status already flipped and is rejected. Does not itself trigger extraction — the
     * caller does that only after this method (and its transaction) has committed.
     */
    @Transactional
    public ManuscriptProcessingTransaction startProcessing(String transactionId, String actorUsername) {
        ManuscriptProcessingTransaction transaction = repository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));

        if (!STATUS_PENDING_PROCESSING.equals(transaction.getStatus())) {
            throw new IllegalStateException(
                    "This manuscript is no longer pending processing (current status: "
                            + transaction.getStatus() + ") — someone may have already claimed it.");
        }
        if (!transaction.isPreviewConfirmed()) {
            throw new IllegalStateException(
                    "This manuscript hasn't been previewed yet — check its pages on Preview Manuscript and save first.");
        }

        Map<String, Object> before = snapshot(transaction);
        transaction.setStatus(STATUS_UNDER_PROCESSING);
        transaction.setProcessingStartedBy(actorUsername);
        transaction.setProcessingStartedAt(OffsetDateTime.now());
        ManuscriptProcessingTransaction saved = repository.save(transaction);

        transactionLogService.record("Manuscript", saved.getTransactionId(), "EDIT", before, snapshot(saved),
                actorUsername);
        return saved;
    }

    /** Digital Typing's "Failed" list — newest first. */
    public List<ManuscriptProcessingTransaction> findFailed() {
        return repository.findByStatusOrderByCreatedAtDesc(STATUS_FAILED);
    }

    /**
     * Digital Typing's "Retry extraction" on a failed manuscript: back to being typed, by whoever
     * retries it — the caller then starts the extraction again from the start (as Start Processing).
     */
    @Transactional
    public ManuscriptProcessingTransaction retryExtraction(String transactionId, String actorUsername) {
        ManuscriptProcessingTransaction transaction = repository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));
        if (!STATUS_FAILED.equals(transaction.getStatus())) {
            throw new IllegalStateException("Only a failed extraction can be retried (current status: "
                    + transaction.getStatus() + ").");
        }
        Map<String, Object> before = snapshot(transaction);
        before.put("failureReason", transaction.getFailureReason());
        transaction.setStatus(STATUS_UNDER_PROCESSING);
        transaction.setFailureReason(null);
        transaction.setProcessingStartedBy(actorUsername);
        transaction.setProcessingStartedAt(OffsetDateTime.now());
        transaction.setUpdatedAt(OffsetDateTime.now());
        ManuscriptProcessingTransaction saved = repository.save(transaction);
        Map<String, Object> after = snapshot(saved);
        after.put("action", "retry extraction");
        transactionLogService.record("Manuscript", saved.getTransactionId(), "EDIT", before, after, actorUsername);
        return saved;
    }

    private Map<String, Object> snapshot(ManuscriptProcessingTransaction t) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("status", t.getStatus());
        map.put("priority", t.getPriority());
        map.put("subject", subjectMasterRepository.findById(t.getSubjectId())
                .map(SubjectMaster::getSubjectName).orElse(null));
        map.put("code", t.getCode());
        map.put("originalFileName", t.getOriginalFileName());
        return map;
    }

    private void requireValidFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("A PDF or image file is required");
        }
        if (!ALLOWED_FILE_TYPES.contains(file.getContentType())) {
            throw new IllegalArgumentException("Unsupported file type: " + file.getContentType()
                    + " (expected a PDF or image)");
        }
        UploadLimits.requireAtMost(file.getSize(), UploadLimits.MANUSCRIPT_MAX_BYTES);
    }

    /** Format PM-{yyyyMMdd}-{6 random chars}; retried on the astronomically unlikely collision. */
    private String generateTransactionId(LocalDate processingDate) {
        String datePart = processingDate.format(ID_DATE_FORMAT);
        for (int attempt = 0; attempt < 10; attempt++) {
            String candidate = "PM-" + datePart + "-" + randomSuffix();
            if (!repository.existsById(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("Could not generate a unique transaction ID, please retry");
    }

    private String randomSuffix() {
        StringBuilder sb = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            sb.append(ID_ALPHABET.charAt(RANDOM.nextInt(ID_ALPHABET.length())));
        }
        return sb.toString();
    }

    private String blankToNull(String value) {
        return (value == null || value.isBlank()) ? null : value;
    }
}
