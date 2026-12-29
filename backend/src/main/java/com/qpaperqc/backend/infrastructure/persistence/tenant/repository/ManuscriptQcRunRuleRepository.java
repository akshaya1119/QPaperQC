package com.qpaperqc.backend.infrastructure.persistence.tenant.repository;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcRunRule;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ManuscriptQcRunRuleRepository extends JpaRepository<ManuscriptQcRunRule, UUID> {

    List<ManuscriptQcRunRule> findByRunId(UUID runId);

    /** Each rule's latest result as of run {@code runId} — see
     * {@link ManuscriptQcErrorRepository#findCurrentAsOfRun}. */
    @Query(value = """
            WITH target AS (
                SELECT transaction_id, executed_at FROM manuscript_qc_runs WHERE run_id = :runId
            )
            SELECT * FROM (
                SELECT DISTINCT ON (rr.rule_id) rr.*
                FROM manuscript_qc_run_rules rr
                JOIN manuscript_qc_runs r ON r.run_id = rr.run_id
                JOIN target t ON t.transaction_id = r.transaction_id AND r.executed_at <= t.executed_at
                ORDER BY rr.rule_id, r.executed_at DESC
            ) current_rules
            ORDER BY rule_name
            """, nativeQuery = true)
    List<ManuscriptQcRunRule> findCurrentAsOfRun(@Param("runId") UUID runId);

    /** Projection for {@link #countDistinctRulesPerTransaction()}. */
    interface TransactionRuleCount {
        String getTransactionId();
        Long getRulesChecked();
    }

    /** Counts how many distinct catalog rules have been executed across all QC runs per manuscript. */
    @Query(value = """
            SELECT r.transaction_id AS transactionId,
                   COUNT(DISTINCT rr.rule_id) AS rulesChecked
            FROM manuscript_qc_runs r
            JOIN manuscript_qc_run_rules rr ON rr.run_id = r.run_id
            GROUP BY r.transaction_id
            """, nativeQuery = true)
    List<TransactionRuleCount> countDistinctRulesPerTransaction();
}
