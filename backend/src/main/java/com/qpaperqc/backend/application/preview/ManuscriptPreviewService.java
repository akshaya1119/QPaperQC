package com.qpaperqc.backend.application.preview;

import com.qpaperqc.backend.application.ai.AiUsageContext;
import com.qpaperqc.backend.application.ManuscriptProcessingService;
import com.qpaperqc.backend.application.TransactionLogService;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import com.qpaperqc.backend.infrastructure.storage.FileStorageService;
import com.qpaperqc.backend.infrastructure.tenant.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Preview Manuscript — between Receiving Manuscript and Digital Typing. The user checks every page's
 * orientation, turns the wrong ones and saves; Digital Typing refuses a manuscript until this is
 * saved. Turning keeps the uploaded file and points the manuscript at a turned copy, so extraction,
 * QC and every document viewer use the corrected pages from then on.
 */
@Service
public class ManuscriptPreviewService {

    private static final String PDF = "application/pdf";

    private final ManuscriptProcessingTransactionRepository repository;
    private final FileStorageService fileStorageService;
    private final PageOrientationDetector orientationDetector;
    private final TransactionLogService transactionLogService;
    private final ObjectMapper objectMapper;

    public ManuscriptPreviewService(ManuscriptProcessingTransactionRepository repository,
                                    FileStorageService fileStorageService,
                                    PageOrientationDetector orientationDetector,
                                    TransactionLogService transactionLogService,
                                    ObjectMapper objectMapper) {
        this.repository = repository;
        this.fileStorageService = fileStorageService;
        this.orientationDetector = orientationDetector;
        this.transactionLogService = transactionLogService;
        this.objectMapper = objectMapper;
    }

    /** Every manuscript still waiting for Digital Typing — previewed or not, so a preview can be redone before typing. */
    public List<ManuscriptProcessingTransaction> queue() {
        return repository.findPendingQueue();
    }

    public ManuscriptProcessingTransaction get(String transactionId) {
        return repository.findById(transactionId)
                .orElseThrow(() -> new NoSuchElementException("Transaction not found: " + transactionId));
    }

    /** The AI's suggested clockwise turn per page (null = unsure), or null if the check hasn't run on this file. */
    public List<Integer> suggestions(ManuscriptProcessingTransaction transaction) {
        String json = transaction.getOrientationSuggestions();
        return json == null ? null : objectMapper.readValue(json, new TypeReference<List<Integer>>() { });
    }

    /**
     * Runs the AI orientation check, unless it already ran on the current file. Deliberately not one
     * database transaction: the AI calls take several seconds, and the result is stored only if the
     * file wasn't changed (saved with turns) meanwhile.
     */
    public List<Integer> detectOrientation(String transactionId) {
        ManuscriptProcessingTransaction transaction = requirePending(get(transactionId));
        List<Integer> cached = suggestions(transaction);
        if (cached != null) {
            return cached;
        }

        String filePath = transaction.getFilePath();
        List<Integer> detected;
        org.slf4j.MDC.put(AiUsageContext.MDC_TRANSACTION, transactionId);
        try {
            detected = orientationDetector.detect(fileStorageService.read(filePath), transaction.getFileContentType());
        } finally {
            org.slf4j.MDC.remove(AiUsageContext.MDC_TRANSACTION);
        }

        ManuscriptProcessingTransaction fresh = get(transactionId);
        if (filePath.equals(fresh.getFilePath())) {
            fresh.setOrientationSuggestions(objectMapper.writeValueAsString(detected));
            fresh.setOrientationCheckedAt(OffsetDateTime.now());
            repository.save(fresh);
        }
        return detected;
    }

    /**
     * Saves the preview: turns the listed pages (1-indexed page → clockwise degrees, multiples of 90)
     * and marks the manuscript ready for Digital Typing. With no turns the file is left as it is.
     */
    @Transactional
    public ManuscriptProcessingTransaction save(String transactionId, Map<Integer, Integer> turns, String actorUsername) {
        ManuscriptProcessingTransaction transaction = requirePending(get(transactionId));

        Map<Integer, Integer> effective = new TreeMap<>();
        turns.forEach((page, degrees) -> {
            int turn = ManuscriptPageRotator.normalize(degrees == null ? 0 : degrees);
            if (page == null || page < 1) {
                throw new IllegalArgumentException("Invalid page number: " + page);
            }
            if (turn != 0) {
                effective.put(page, turn);
            }
        });
        boolean isPdf = PDF.equals(transaction.getFileContentType());
        if (!isPdf && effective.keySet().stream().anyMatch(page -> page != 1)) {
            throw new IllegalArgumentException("This manuscript is a single image — it has only page 1");
        }

        Map<String, Object> before = snapshot(transaction);

        if (!effective.isEmpty()) {
            String currentPath = transaction.getFilePath();
            byte[] current = fileStorageService.read(currentPath);
            byte[] turned = isPdf
                    ? ManuscriptPageRotator.rotatePdf(current, effective)
                    : ManuscriptPageRotator.rotateImage(current, effective.get(1));
            FileStorageService.StoredFile stored = fileStorageService.storeBytes(turned,
                    "manuscripts/" + TenantContext.get() + "/" + transactionId, isPdf ? ".pdf" : ".png");

            if (transaction.getOriginalFilePath() == null) {
                transaction.setOriginalFilePath(currentPath);
            } else if (!currentPath.equals(transaction.getOriginalFilePath())) {
                // An earlier turned copy (the upload itself is always kept) — removed only once the
                // manuscript no longer points at it, i.e. after this save commits.
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCommit() {
                        fileStorageService.delete(currentPath);
                    }
                });
            }
            transaction.setFilePath(stored.relativePath());
            transaction.setFileContentType(isPdf ? PDF : "image/png");
            transaction.setOrientationSuggestions(shiftSuggestions(suggestions(transaction), effective));
        }

        transaction.setPreviewConfirmed(true);
        transaction.setPreviewConfirmedBy(actorUsername);
        transaction.setPreviewConfirmedAt(OffsetDateTime.now());
        transaction.setUpdatedAt(OffsetDateTime.now());
        ManuscriptProcessingTransaction saved = repository.save(transaction);

        Map<String, Object> after = snapshot(saved);
        after.put("pagesTurned", effective.isEmpty() ? "none" : describe(effective));
        transactionLogService.record("Manuscript", saved.getTransactionId(), "EDIT", before, after, actorUsername);
        return saved;
    }

    /** After turning, a page the AI said needed 90° and was turned 90° now needs 0° — keeps the badges right without re-checking. */
    private String shiftSuggestions(List<Integer> suggestions, Map<Integer, Integer> turns) {
        if (suggestions == null) {
            return null;
        }
        List<Integer> shifted = new ArrayList<>(suggestions.size());
        for (int i = 0; i < suggestions.size(); i++) {
            Integer s = suggestions.get(i);
            shifted.add(s == null ? null : ManuscriptPageRotator.normalize(s - turns.getOrDefault(i + 1, 0)));
        }
        return objectMapper.writeValueAsString(shifted);
    }

    private static String describe(Map<Integer, Integer> turns) {
        List<String> parts = new ArrayList<>();
        turns.forEach((page, turn) -> parts.add("p" + page + " " + turn + "°"));
        return String.join(", ", parts);
    }

    private ManuscriptProcessingTransaction requirePending(ManuscriptProcessingTransaction transaction) {
        if (!ManuscriptProcessingService.STATUS_PENDING_PROCESSING.equals(transaction.getStatus())) {
            throw new IllegalStateException("This manuscript has already gone to Digital Typing (status: "
                    + transaction.getStatus() + ") — its pages can no longer be turned.");
        }
        return transaction;
    }

    private static Map<String, Object> snapshot(ManuscriptProcessingTransaction t) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("originalFileName", t.getOriginalFileName());
        map.put("previewConfirmed", t.isPreviewConfirmed());
        map.put("previewConfirmedBy", Objects.toString(t.getPreviewConfirmedBy(), null));
        return map;
    }
}
