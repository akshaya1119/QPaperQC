package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.TransactionLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public interface TransactionLogRepository extends JpaRepository<TransactionLog, UUID> {

    @Query(value = """
            SELECT * FROM transaction_logs t
            WHERE (CAST(:fromDate AS timestamptz) IS NULL OR t.changed_at >= CAST(:fromDate AS timestamptz))
              AND (CAST(:toDate AS timestamptz) IS NULL OR t.changed_at < CAST(:toDate AS timestamptz))
              AND (CAST(:username AS text) IS NULL OR t.changed_by_username ILIKE CONCAT('%', CAST(:username AS text), '%'))
              AND (CAST(:entityType AS text) IS NULL OR t.entity_type = CAST(:entityType AS text))
              AND (CAST(:recordId AS text) IS NULL OR t.record_id = CAST(:recordId AS text))
              AND (CAST(:beforeText AS text) IS NULL OR t.before_data ILIKE CONCAT('%', CAST(:beforeText AS text), '%'))
              AND (CAST(:afterText AS text) IS NULL OR t.after_data ILIKE CONCAT('%', CAST(:afterText AS text), '%'))
            ORDER BY t.changed_at DESC
            """, nativeQuery = true)
    List<TransactionLog> search(@Param("fromDate") OffsetDateTime fromDate,
                                 @Param("toDate") OffsetDateTime toDate,
                                 @Param("username") String username,
                                 @Param("entityType") String entityType,
                                 @Param("recordId") String recordId,
                                 @Param("beforeText") String beforeText,
                                 @Param("afterText") String afterText);

    /** Same filters as {@link #search}, one page at a time (newest first) with a total count. */
    @Query(value = """
            SELECT * FROM transaction_logs t
            WHERE (CAST(:fromDate AS timestamptz) IS NULL OR t.changed_at >= CAST(:fromDate AS timestamptz))
              AND (CAST(:toDate AS timestamptz) IS NULL OR t.changed_at < CAST(:toDate AS timestamptz))
              AND (CAST(:username AS text) IS NULL OR t.changed_by_username ILIKE CONCAT('%', CAST(:username AS text), '%'))
              AND (CAST(:entityType AS text) IS NULL OR t.entity_type = CAST(:entityType AS text))
              AND (CAST(:recordId AS text) IS NULL OR t.record_id = CAST(:recordId AS text))
              AND (CAST(:beforeText AS text) IS NULL OR t.before_data ILIKE CONCAT('%', CAST(:beforeText AS text), '%'))
              AND (CAST(:afterText AS text) IS NULL OR t.after_data ILIKE CONCAT('%', CAST(:afterText AS text), '%'))
            ORDER BY t.changed_at DESC, t.id
            """,
            countQuery = """
            SELECT count(*) FROM transaction_logs t
            WHERE (CAST(:fromDate AS timestamptz) IS NULL OR t.changed_at >= CAST(:fromDate AS timestamptz))
              AND (CAST(:toDate AS timestamptz) IS NULL OR t.changed_at < CAST(:toDate AS timestamptz))
              AND (CAST(:username AS text) IS NULL OR t.changed_by_username ILIKE CONCAT('%', CAST(:username AS text), '%'))
              AND (CAST(:entityType AS text) IS NULL OR t.entity_type = CAST(:entityType AS text))
              AND (CAST(:recordId AS text) IS NULL OR t.record_id = CAST(:recordId AS text))
              AND (CAST(:beforeText AS text) IS NULL OR t.before_data ILIKE CONCAT('%', CAST(:beforeText AS text), '%'))
              AND (CAST(:afterText AS text) IS NULL OR t.after_data ILIKE CONCAT('%', CAST(:afterText AS text), '%'))
            """,
            nativeQuery = true)
    Page<TransactionLog> searchPage(@Param("fromDate") OffsetDateTime fromDate,
                                    @Param("toDate") OffsetDateTime toDate,
                                    @Param("username") String username,
                                    @Param("entityType") String entityType,
                                    @Param("recordId") String recordId,
                                    @Param("beforeText") String beforeText,
                                    @Param("afterText") String afterText,
                                    Pageable pageable);

    List<TransactionLog> findByEntityTypeAndRecordIdInOrderByChangedAtDesc(String entityType, java.util.Collection<String> recordIds);
}
