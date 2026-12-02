package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcError;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public interface ManuscriptQcErrorRepository extends JpaRepository<ManuscriptQcError, UUID> {

    List<ManuscriptQcError> findByRunId(UUID runId);

    /**
     * The errors in force as of run {@code runId}: for each rule, those of the latest run (up to and
     * including this one, same manuscript) that included that rule. Re-running some rules replaces
     * only their own earlier errors; every other rule's errors — and their review status — stay.
     */
    @Query(value = """
            WITH target AS (
                SELECT transaction_id, executed_at FROM manuscript_qc_runs WHERE run_id = :runId
            ),
            current_rules AS (
                SELECT DISTINCT ON (rr.rule_id) rr.run_id, rr.rule_id
                FROM manuscript_qc_run_rules rr
                JOIN manuscript_qc_runs r ON r.run_id = rr.run_id
                JOIN target t ON t.transaction_id = r.transaction_id AND r.executed_at <= t.executed_at
                ORDER BY rr.rule_id, r.executed_at DESC
            )
            SELECT e.*
            FROM manuscript_qc_errors e
            JOIN current_rules cr ON cr.run_id = e.run_id AND cr.rule_id = e.rule_id
            ORDER BY e.created_at, e.error_id
            """, nativeQuery = true)
    List<ManuscriptQcError> findCurrentAsOfRun(@Param("runId") UUID runId);

    /**
     * Reports → "Error Report" — each manuscript's CURRENT errors: for every rule, the errors of the
     * latest run that included that rule (a rule re-run replaces only its own earlier errors; a
     * re-check never double-counts the old run's errors alongside the new one), filtered by Program/Subject/manuscript name/when the run executed,
     * and optionally narrowed to one exact manuscript (the drill-down after picking a row from
     * {@link #searchManuscriptSummaries}). {@code question_number IS NULL} is how the caller tells
     * a document-level finding apart from a question-level one — same convention
     * {@link com.qpaperqc.backend.application.qc.DetectedQcError} already uses.
     */
    @Query(value = """
            WITH latest_runs AS (
                SELECT DISTINCT ON (transaction_id) run_id, transaction_id, executed_at
                FROM manuscript_qc_runs
                ORDER BY transaction_id, executed_at DESC
            ),
            current_rules AS (
                SELECT DISTINCT ON (r.transaction_id, rr.rule_id) rr.run_id, rr.rule_id
                FROM manuscript_qc_run_rules rr
                JOIN manuscript_qc_runs r ON r.run_id = rr.run_id
                ORDER BY r.transaction_id, rr.rule_id, r.executed_at DESC
            )
            SELECT
                t.transaction_id AS transactionId,
                p.program_name AS programName,
                s.subject_name AS subjectName,
                t.original_file_name AS originalFileName,
                t.code AS code,
                lr.executed_at AS runExecutedAt,
                e.rule_name AS ruleName,
                e.category AS category,
                e.severity AS severity,
                e.question_number AS questionNumber,
                e.language AS language,
                e.description AS description,
                e.detected_text AS detectedText,
                e.suggested_correction AS suggestedCorrection,
                e.status AS status,
                eq.page_number AS pageNumber
            FROM manuscript_qc_errors e
            JOIN current_rules cr ON cr.run_id = e.run_id AND cr.rule_id = e.rule_id
            JOIN latest_runs lr ON lr.transaction_id = e.transaction_id
            JOIN manuscript_processing_transactions t ON t.transaction_id = e.transaction_id
            JOIN program_masters p ON p.program_id = t.program_id
            JOIN subject_masters s ON s.subject_id = t.subject_id
            LEFT JOIN extracted_questions eq ON eq.id = e.question_id
            WHERE (CAST(:programId AS uuid) IS NULL OR t.program_id = CAST(:programId AS uuid))
              AND (CAST(:subjectId AS uuid) IS NULL OR t.subject_id = CAST(:subjectId AS uuid))
              AND (CAST(:fileName AS text) IS NULL OR t.original_file_name ILIKE CONCAT('%', CAST(:fileName AS text), '%'))
              AND (CAST(:fromDate AS timestamptz) IS NULL OR lr.executed_at >= CAST(:fromDate AS timestamptz))
              AND (CAST(:toDate AS timestamptz) IS NULL OR lr.executed_at < CAST(:toDate AS timestamptz))
              AND (CAST(:transactionId AS text) IS NULL OR t.transaction_id = CAST(:transactionId AS text))
            ORDER BY t.original_file_name, lr.executed_at DESC, e.question_number NULLS FIRST
            """, nativeQuery = true)
    List<ErrorReportRowProjection> searchLatestRunErrors(@Param("programId") UUID programId,
                                                          @Param("subjectId") UUID subjectId,
                                                          @Param("fileName") String fileName,
                                                          @Param("fromDate") OffsetDateTime fromDate,
                                                          @Param("toDate") OffsetDateTime toDate,
                                                          @Param("transactionId") String transactionId);

    /**
     * One row per matching manuscript (same filters as {@link #searchLatestRunErrors}, minus the
     * exact-manuscript drill-down) — backs the Error Report's manuscript list, shown when a search
     * matches more than one manuscript so the operator picks one before seeing its error detail
     * rather than scrolling one giant flat table with Program/Subject/etc. repeated on every row.
     */
    @Query(value = """
            WITH latest_runs AS (
                SELECT DISTINCT ON (transaction_id) run_id, transaction_id, executed_at
                FROM manuscript_qc_runs
                ORDER BY transaction_id, executed_at DESC
            ),
            current_rules AS (
                SELECT DISTINCT ON (r.transaction_id, rr.rule_id) rr.run_id, rr.rule_id
                FROM manuscript_qc_run_rules rr
                JOIN manuscript_qc_runs r ON r.run_id = rr.run_id
                ORDER BY r.transaction_id, rr.rule_id, r.executed_at DESC
            )
            SELECT
                t.transaction_id AS transactionId,
                p.program_name AS programName,
                s.subject_name AS subjectName,
                t.original_file_name AS originalFileName,
                t.code AS code,
                lr.executed_at AS runExecutedAt,
                COUNT(*) AS errorCount
            FROM manuscript_qc_errors e
            JOIN current_rules cr ON cr.run_id = e.run_id AND cr.rule_id = e.rule_id
            JOIN latest_runs lr ON lr.transaction_id = e.transaction_id
            JOIN manuscript_processing_transactions t ON t.transaction_id = e.transaction_id
            JOIN program_masters p ON p.program_id = t.program_id
            JOIN subject_masters s ON s.subject_id = t.subject_id
            WHERE (CAST(:programId AS uuid) IS NULL OR t.program_id = CAST(:programId AS uuid))
              AND (CAST(:subjectId AS uuid) IS NULL OR t.subject_id = CAST(:subjectId AS uuid))
              AND (CAST(:fileName AS text) IS NULL OR t.original_file_name ILIKE CONCAT('%', CAST(:fileName AS text), '%'))
              AND (CAST(:fromDate AS timestamptz) IS NULL OR lr.executed_at >= CAST(:fromDate AS timestamptz))
              AND (CAST(:toDate AS timestamptz) IS NULL OR lr.executed_at < CAST(:toDate AS timestamptz))
            GROUP BY t.transaction_id, p.program_name, s.subject_name, t.original_file_name, t.code, lr.executed_at
            ORDER BY t.original_file_name
            """, nativeQuery = true)
    List<ErrorReportManuscriptSummaryProjection> searchManuscriptSummaries(@Param("programId") UUID programId,
                                                                            @Param("subjectId") UUID subjectId,
                                                                            @Param("fileName") String fileName,
                                                                            @Param("fromDate") OffsetDateTime fromDate,
                                                                            @Param("toDate") OffsetDateTime toDate);

    /** Per-severity error counts for the same matching set as {@link #searchManuscriptSummaries},
     * merged in by transaction id server-side to build each summary row's severity breakdown. */
    @Query(value = """
            WITH latest_runs AS (
                SELECT DISTINCT ON (transaction_id) run_id, transaction_id, executed_at
                FROM manuscript_qc_runs
                ORDER BY transaction_id, executed_at DESC
            ),
            current_rules AS (
                SELECT DISTINCT ON (r.transaction_id, rr.rule_id) rr.run_id, rr.rule_id
                FROM manuscript_qc_run_rules rr
                JOIN manuscript_qc_runs r ON r.run_id = rr.run_id
                ORDER BY r.transaction_id, rr.rule_id, r.executed_at DESC
            )
            SELECT
                t.transaction_id AS transactionId,
                e.severity AS severity,
                COUNT(*) AS count
            FROM manuscript_qc_errors e
            JOIN current_rules cr ON cr.run_id = e.run_id AND cr.rule_id = e.rule_id
            JOIN latest_runs lr ON lr.transaction_id = e.transaction_id
            JOIN manuscript_processing_transactions t ON t.transaction_id = e.transaction_id
            WHERE (CAST(:programId AS uuid) IS NULL OR t.program_id = CAST(:programId AS uuid))
              AND (CAST(:subjectId AS uuid) IS NULL OR t.subject_id = CAST(:subjectId AS uuid))
              AND (CAST(:fileName AS text) IS NULL OR t.original_file_name ILIKE CONCAT('%', CAST(:fileName AS text), '%'))
              AND (CAST(:fromDate AS timestamptz) IS NULL OR lr.executed_at >= CAST(:fromDate AS timestamptz))
              AND (CAST(:toDate AS timestamptz) IS NULL OR lr.executed_at < CAST(:toDate AS timestamptz))
            GROUP BY t.transaction_id, e.severity
            """, nativeQuery = true)
    List<ErrorReportSeverityCountProjection> searchSeverityCounts(@Param("programId") UUID programId,
                                                                   @Param("subjectId") UUID subjectId,
                                                                   @Param("fileName") String fileName,
                                                                   @Param("fromDate") OffsetDateTime fromDate,
                                                                   @Param("toDate") OffsetDateTime toDate);

    /** Paper QC deleting a question: its errors go with it (they describe a question that no longer exists). */
    @Modifying
    @Query(value = "DELETE FROM manuscript_qc_errors WHERE question_id = :questionId", nativeQuery = true)
    int deleteByQuestionId(@Param("questionId") UUID questionId);

    /** …and an error elsewhere that pointed at it (e.g. "duplicate of") no longer does. */
    @Modifying
    @Query(value = "UPDATE manuscript_qc_errors SET related_question_id = NULL WHERE related_question_id = :questionId",
            nativeQuery = true)
    int clearRelatedQuestion(@Param("questionId") UUID questionId);
}
