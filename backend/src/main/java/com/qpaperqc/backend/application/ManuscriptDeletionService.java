package com.qpaperqc.backend.application;

import com.qpaperqc.backend.infrastructure.storage.FileStorageService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Permanently deletes ONE manuscript and everything that belongs to it: extracted and transferred
 * questions, QC runs and errors, jumbling runs/exports/keys, IDML imports, AI usage records, its
 * history in the transaction and activity logs, and its files on disk. Masters (programs, subjects,
 * rules, paper settings ...) are never touched.
 *
 * <p>Off unless {@code app.data-deletion.enabled} is true, and it needs a password that is set in
 * the server's settings ({@code DATA_DELETION_PASSWORD}) — not stored in the database. Five wrong
 * passwords lock that user out for 15 minutes. All database deletes happen in one transaction, so
 * a failure leaves everything as it was; files are removed only after it commits.
 */
@Service
public class ManuscriptDeletionService {

    private static final Logger log = LoggerFactory.getLogger(ManuscriptDeletionService.class);
    private static final int MAX_WRONG_TRIES = 5;
    private static final Duration LOCK_FOR = Duration.ofMinutes(15);

    /** Thrown for a wrong password or a locked-out user; the controller shows its message. */
    public static class DeletionRefusedException extends RuntimeException {
        public DeletionRefusedException(String message) {
            super(message);
        }
    }

    private record Attempts(int wrong, Instant lockedUntil) {}

    private final boolean enabled;
    private final byte[] passwordBytes;
    private final FileStorageService fileStorageService;
    private final TransactionLogService transactionLogService;
    private final TransactionTemplate tx;
    private final Map<String, Attempts> attempts = new ConcurrentHashMap<>();

    @PersistenceContext
    private EntityManager em;

    public ManuscriptDeletionService(@Value("${app.data-deletion.enabled:false}") boolean enabled,
                                     @Value("${app.data-deletion.password:}") String password,
                                     FileStorageService fileStorageService,
                                     TransactionLogService transactionLogService,
                                     @Qualifier("tenantTransactionManager") PlatformTransactionManager tenantTransactionManager) {
        this.enabled = enabled && password != null && !password.isBlank();
        this.passwordBytes = (password == null ? "" : password).getBytes(StandardCharsets.UTF_8);
        this.fileStorageService = fileStorageService;
        this.transactionLogService = transactionLogService;
        this.tx = new TransactionTemplate(tenantTransactionManager);
    }

    public boolean isEnabled() {
        return enabled;
    }

    /** Deletes the manuscript; returns how many rows were removed per kind, plus "files". */
    public Map<String, Integer> delete(String transactionId, String suppliedPassword, String username) {
        if (!enabled) {
            throw new DeletionRefusedException("Deleting manuscripts is not enabled on this system");
        }
        checkPassword(suppliedPassword, username);

        Set<String> files = new LinkedHashSet<>();
        Map<String, Integer> counts = tx.execute(status -> {
            boolean exists = !em.createNativeQuery(
                            "SELECT 1 FROM manuscript_processing_transactions WHERE transaction_id = :t")
                    .setParameter("t", transactionId).getResultList().isEmpty();
            if (!exists) {
                throw new NoSuchElementException("Manuscript not found: " + transactionId);
            }
            files.addAll(collectFiles(transactionId));
            return deleteRows(transactionId);
        });

        int filesRemoved = 0;
        for (String f : files) {
            if (fileStorageService.deleteIfInsideStorage(f)) {
                filesRemoved++;
            }
        }

        // The only trace that remains: who deleted which manuscript and when — no content.
        Map<String, Object> after = new LinkedHashMap<>(counts);
        after.put("files", filesRemoved);
        transactionLogService.record("ManuscriptDeleted", transactionId, "DELETE", null, after, username);
        log.info("Manuscript {} deleted by {}: {} rows, {} files", transactionId, username,
                counts.values().stream().mapToInt(Integer::intValue).sum(), filesRemoved);

        Map<String, Integer> result = new LinkedHashMap<>(counts);
        result.put("files", filesRemoved);
        return result;
    }

    private void checkPassword(String supplied, String username) {
        String key = username == null ? "" : username;
        Attempts current = attempts.get(key);
        Instant now = Instant.now();
        if (current != null && current.lockedUntil() != null && current.lockedUntil().isAfter(now)) {
            long minutes = Math.max(1, Duration.between(now, current.lockedUntil()).toMinutes() + 1);
            throw new DeletionRefusedException("Too many wrong passwords. Try again in " + minutes + " minutes.");
        }
        boolean ok = supplied != null
                && MessageDigest.isEqual(passwordBytes, supplied.getBytes(StandardCharsets.UTF_8));
        if (ok) {
            attempts.remove(key);
            return;
        }
        int wrong = (current == null || (current.lockedUntil() != null && !current.lockedUntil().isAfter(now)))
                ? 1 : current.wrong() + 1;
        attempts.put(key, new Attempts(wrong, wrong >= MAX_WRONG_TRIES ? now.plus(LOCK_FOR) : null));
        log.warn("Wrong manuscript-deletion password from {} ({} of {})", key, wrong, MAX_WRONG_TRIES);
        throw new DeletionRefusedException("Wrong password");
    }

    /** Every stored file that belongs to the manuscript (paths relative to the storage folder). */
    @SuppressWarnings("unchecked")
    private List<String> collectFiles(String t) {
        String[] queries = {
                "SELECT file_path FROM manuscript_processing_transactions WHERE transaction_id = :t",
                "SELECT original_file_path FROM manuscript_processing_transactions WHERE transaction_id = :t",
                "SELECT storage_path FROM idml_import_batches WHERE transaction_id = :t",
                "SELECT q.image_path FROM idml_import_questions q JOIN idml_import_batches b ON b.id = q.batch_id WHERE b.transaction_id = :t",
                "SELECT c.storage_path FROM jumbling_export_copies c JOIN jumbling_export_batches b ON b.id = c.batch_id "
                        + "JOIN jumbling_runs r ON r.id = b.run_id WHERE r.transaction_id = :t",
                "SELECT c.storage_path FROM jumbling_key_export_copies c JOIN jumbling_key_export_batches b ON b.id = c.batch_id "
                        + "WHERE b.run_id IN (SELECT id FROM jumbling_runs WHERE transaction_id = :t) "
                        + "OR b.master_key_id IN (SELECT id FROM jumbling_master_keys WHERE transaction_id = :t)",
                "SELECT q.image_path FROM extracted_questions q JOIN extraction_records e ON e.id = q.extraction_record_id WHERE e.transaction_id = :t",
                "SELECT g.image_path FROM extracted_question_groups g JOIN extraction_records e ON e.id = g.extraction_record_id WHERE e.transaction_id = :t",
                "SELECT q.image_path FROM master_content_questions q JOIN master_content_batches b ON b.id = q.batch_id WHERE b.transaction_id = :t",
                "SELECT g.image_path FROM master_content_question_groups g JOIN master_content_batches b ON b.id = g.batch_id WHERE b.transaction_id = :t",
        };
        Set<String> paths = new LinkedHashSet<>();
        for (String sql : queries) {
            for (Object row : em.createNativeQuery(sql).setParameter("t", t).getResultList()) {
                if (row != null && !row.toString().isBlank()) {
                    paths.add(row.toString());
                }
            }
        }
        return List.copyOf(paths);
    }

    /** The database part: children first, then the manuscript row, all in the caller's transaction. */
    private Map<String, Integer> deleteRows(String t) {
        String copyIds = "(SELECT c.id FROM jumbling_run_copies c JOIN jumbling_runs r ON r.id = c.run_id WHERE r.transaction_id = :t)";
        String runIds = "(SELECT id FROM jumbling_runs WHERE transaction_id = :t)";
        String keyIds = "(SELECT id FROM jumbling_master_keys WHERE transaction_id = :t)";
        String keyBatchIds = "(SELECT id FROM jumbling_key_export_batches WHERE run_id IN " + runIds + " OR master_key_id IN " + keyIds + ")";
        String exportBatchIds = "(SELECT id FROM jumbling_export_batches WHERE run_id IN " + runIds + ")";
        String idmlBatchIds = "(SELECT id FROM idml_import_batches WHERE transaction_id = :t)";
        String qcRunIds = "(SELECT run_id FROM manuscript_qc_runs WHERE transaction_id = :t)";

        Map<String, Integer> counts = new LinkedHashMap<>();
        // History in the transaction log — looked up first, while the child rows still exist.
        counts.put("transactionLog", run("DELETE FROM transaction_logs WHERE record_id = :t"
                + " OR record_id IN (SELECT CAST(error_id AS text) FROM manuscript_qc_errors WHERE transaction_id = :t)"
                + " OR record_id IN (SELECT CAST(q.id AS text) FROM extracted_questions q JOIN extraction_records e ON e.id = q.extraction_record_id WHERE e.transaction_id = :t)"
                + " OR record_id IN (SELECT CAST(run_id AS text) FROM manuscript_qc_runs WHERE transaction_id = :t)"
                + " OR record_id IN (SELECT CAST(id AS text) FROM master_content_batches WHERE transaction_id = :t)"
                + " OR record_id IN (SELECT CAST(id AS text) FROM idml_import_batches WHERE transaction_id = :t)"
                + " OR record_id IN (SELECT CAST(id AS text) FROM jumbling_runs WHERE transaction_id = :t)"
                + " OR record_id IN (SELECT CAST(id AS text) FROM jumbling_master_keys WHERE transaction_id = :t)"
                + " OR record_id IN (SELECT CAST(id AS text) FROM extraction_records WHERE transaction_id = :t)", t));
        counts.put("activityLog", run("DELETE FROM audit_logs WHERE position(:t in coalesce(activity_description, '')) > 0", t));

        run("DELETE FROM jumbling_run_copy_option_orders WHERE copy_id IN " + copyIds, t);
        run("DELETE FROM jumbling_run_copy_page_sizes WHERE copy_id IN " + copyIds, t);
        run("DELETE FROM jumbling_run_copy_pages WHERE copy_id IN " + copyIds, t);
        run("DELETE FROM jumbling_run_copy_questions WHERE copy_id IN " + copyIds, t);
        run("DELETE FROM jumbling_run_copies WHERE run_id IN " + runIds, t);
        run("DELETE FROM jumbling_export_copies WHERE batch_id IN " + exportBatchIds, t);
        run("DELETE FROM jumbling_export_batches WHERE run_id IN " + runIds, t);
        run("DELETE FROM jumbling_key_export_copies WHERE batch_id IN " + keyBatchIds, t);
        run("DELETE FROM jumbling_key_export_batches WHERE id IN " + keyBatchIds, t);
        run("DELETE FROM jumbling_master_key_entries WHERE master_key_id IN " + keyIds, t);
        run("DELETE FROM jumbling_master_keys WHERE transaction_id = :t", t);
        counts.put("jumblingRuns", run("DELETE FROM jumbling_runs WHERE transaction_id = :t", t));

        run("DELETE FROM idml_import_questions WHERE batch_id IN " + idmlBatchIds, t);
        run("DELETE FROM idml_question_formats WHERE transaction_id = :t", t);
        counts.put("idmlImports", run("DELETE FROM idml_import_batches WHERE transaction_id = :t", t));

        counts.put("qcErrors", run("DELETE FROM manuscript_qc_errors WHERE transaction_id = :t", t));
        run("DELETE FROM manuscript_qc_run_rules WHERE run_id IN " + qcRunIds, t);
        counts.put("qcRuns", run("DELETE FROM manuscript_qc_runs WHERE transaction_id = :t", t));

        // Children (questions, options, labels, groups) go with their batch / extraction record.
        counts.put("transferredBatches", run("DELETE FROM master_content_batches WHERE transaction_id = :t", t));
        counts.put("extractions", run("DELETE FROM extraction_records WHERE transaction_id = :t", t));
        counts.put("aiUsage", run("DELETE FROM ai_usage_log WHERE transaction_id = :t", t));
        counts.put("manuscript", run("DELETE FROM manuscript_processing_transactions WHERE transaction_id = :t", t));
        return counts;
    }

    private int run(String sql, String t) {
        return em.createNativeQuery(sql).setParameter("t", t).executeUpdate();
    }
}
