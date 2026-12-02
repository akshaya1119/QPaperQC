package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

public interface ManuscriptProcessingTransactionRepository
        extends JpaRepository<ManuscriptProcessingTransaction, String> {

    /**
     * A single atomic UPDATE rather than read-modify-save — chunks complete concurrently on
     * separate threads, and a read-modify-write from each would drop updates as they overwrite
     * each other's in-memory state.
     */
    @Modifying
    @Transactional
    @Query("UPDATE ManuscriptProcessingTransaction t SET t.completedChunks = t.completedChunks + 1 "
            + "WHERE t.transactionId = :transactionId")
    void incrementCompletedChunks(@Param("transactionId") String transactionId);

    /**
     * Targeted UPDATE of just the live page-progress columns — a full entity save from a chunk
     * thread could clobber completedChunks/status written concurrently by another thread.
     */
    @Modifying
    @Transactional
    @Query("UPDATE ManuscriptProcessingTransaction t SET t.pagesProcessed = :pagesProcessed, "
            + "t.questionsFound = :questionsFound WHERE t.transactionId = :transactionId")
    void updatePageProgress(@Param("transactionId") String transactionId,
                            @Param("pagesProcessed") int pagesProcessed,
                            @Param("questionsFound") int questionsFound);

    /**
     * Powers both the Manuscript Processing Log screen (received-side filters only) and the
     * Reports "Manuscript Status" screen (adds processed-side filters) — mirrors
     * TransactionLogRepository.search(). The processed-side filters key off processing_started_by
     * /_at since there's no distinct "processing completed at" column on this table.
     */
    @Query(value = """
            SELECT * FROM manuscript_processing_transactions t
            WHERE (CAST(:uploadedBy AS text) IS NULL OR t.uploaded_by ILIKE CONCAT('%', CAST(:uploadedBy AS text), '%'))
              AND (CAST(:fromDate AS timestamptz) IS NULL OR t.created_at >= CAST(:fromDate AS timestamptz))
              AND (CAST(:toDate AS timestamptz) IS NULL OR t.created_at < CAST(:toDate AS timestamptz))
              AND (CAST(:fileName AS text) IS NULL OR t.original_file_name ILIKE CONCAT('%', CAST(:fileName AS text), '%'))
              AND (CAST(:code AS text) IS NULL OR t.code ILIKE CONCAT('%', CAST(:code AS text), '%'))
              AND (CAST(:processedBy AS text) IS NULL OR t.processing_started_by ILIKE CONCAT('%', CAST(:processedBy AS text), '%'))
              AND (CAST(:processedFromDate AS timestamptz) IS NULL OR t.processing_started_at >= CAST(:processedFromDate AS timestamptz))
              AND (CAST(:processedToDate AS timestamptz) IS NULL OR t.processing_started_at < CAST(:processedToDate AS timestamptz))
            ORDER BY t.created_at DESC
            """, nativeQuery = true)
    List<ManuscriptProcessingTransaction> search(@Param("uploadedBy") String uploadedBy,
                                                  @Param("fromDate") OffsetDateTime fromDate,
                                                  @Param("toDate") OffsetDateTime toDate,
                                                  @Param("fileName") String fileName,
                                                  @Param("code") String code,
                                                  @Param("processedBy") String processedBy,
                                                  @Param("processedFromDate") OffsetDateTime processedFromDate,
                                                  @Param("processedToDate") OffsetDateTime processedToDate);

    /** Powers the Digital Typing queue — always the same shape (pending, priority-ordered), so no filters needed. */
    @Query("SELECT t FROM ManuscriptProcessingTransaction t WHERE t.status = 'PENDING_PROCESSING' "
            + "ORDER BY t.priority ASC, t.createdAt ASC")
    List<ManuscriptProcessingTransaction> findPendingQueue();

    /** Powers the Error Processing screen's manuscript picker — only fully-typed manuscripts are eligible. */
    List<ManuscriptProcessingTransaction> findByStatusOrderByCreatedAtDesc(String status);

    /**
     * Powers the Error QC screen's manuscript picker — narrower than Error Processing's eligible
     * list: only manuscripts that actually have at least one QC run are worth opening for review.
     */
    @Query(value = """
            SELECT * FROM manuscript_processing_transactions t
            WHERE t.status = 'PROCESSED'
              AND EXISTS (SELECT 1 FROM manuscript_qc_runs r WHERE r.transaction_id = t.transaction_id)
              AND (CAST(:programId AS uuid) IS NULL OR t.program_id = CAST(:programId AS uuid))
              AND (CAST(:subjectId AS uuid) IS NULL OR t.subject_id = CAST(:subjectId AS uuid))
              AND (CAST(:code AS text) IS NULL OR t.code ILIKE CONCAT('%', CAST(:code AS text), '%'))
              AND (CAST(:fileName AS text) IS NULL OR t.original_file_name ILIKE CONCAT('%', CAST(:fileName AS text), '%'))
            ORDER BY t.created_at DESC
            """, nativeQuery = true)
    List<ManuscriptProcessingTransaction> findEligibleForReview(@Param("programId") java.util.UUID programId,
                                                                 @Param("subjectId") java.util.UUID subjectId,
                                                                 @Param("code") String code,
                                                                 @Param("fileName") String fileName);
}
