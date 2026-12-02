package com.qpaperqc.backend.application;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;

/**
 * The Dashboard's figures for a date range (whole days, India time, both ends included).
 */
@Service
public class DashboardService {

    static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    /** Longest range the Dashboard may ask for. */
    static final int MAX_DAYS = 366;

    /**
     * {@code digitallyTyped}: manuscripts whose Digital Typing finished in the range (a manuscript
     * typed again counts once). {@code qcDone}: manuscripts whose QC was completed — sent to Master
     * Content — for the first time in the range. {@code errorsFound}: errors the error checks found
     * in the range, leaving out those a later re-run of the same rule replaced. {@code qcPending}:
     * manuscripts digitally typed but whose QC is not yet done — right now, whatever the range.
     */
    public record Summary(LocalDate from, LocalDate to, long digitallyTyped, long qcDone, long errorsFound,
                          long qcPending) {
    }

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManager;

    @Transactional(readOnly = true)
    public Summary summary(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw new IllegalArgumentException("Choose a From and a To date.");
        }
        if (to.isBefore(from)) {
            throw new IllegalArgumentException("The To date is before the From date.");
        }
        if (from.plusDays(MAX_DAYS).isBefore(to)) {
            throw new IllegalArgumentException("Choose a range of at most a year.");
        }
        OffsetDateTime start = from.atStartOfDay(INDIA).toOffsetDateTime();
        OffsetDateTime end = to.plusDays(1).atStartOfDay(INDIA).toOffsetDateTime();

        long typed = count("""
                SELECT COUNT(DISTINCT transaction_id) FROM extraction_records
                WHERE created_at >= :start AND created_at < :end
                """, start, end);
        long qcDone = count("""
                SELECT COUNT(*) FROM (
                    SELECT transaction_id FROM master_content_batches
                    GROUP BY transaction_id
                    HAVING MIN(transferred_at) >= :start AND MIN(transferred_at) < :end
                ) first_transfers
                """, start, end);
        long errors = count("""
                SELECT COUNT(*) FROM manuscript_qc_errors e
                JOIN manuscript_qc_runs r ON r.run_id = e.run_id
                WHERE e.created_at >= :start AND e.created_at < :end
                  AND NOT EXISTS (
                      SELECT 1 FROM manuscript_qc_run_rules rr2
                      JOIN manuscript_qc_runs r2 ON r2.run_id = rr2.run_id
                      WHERE r2.transaction_id = r.transaction_id AND rr2.rule_id = e.rule_id
                        AND r2.executed_at > r.executed_at)
                """, start, end);
        Number pending = (Number) entityManager.createNativeQuery("""
                SELECT COUNT(DISTINCT x.transaction_id) FROM extraction_records x
                WHERE NOT EXISTS (SELECT 1 FROM master_content_batches b WHERE b.transaction_id = x.transaction_id)
                """).getSingleResult();
        return new Summary(from, to, typed, qcDone, errors, pending.longValue());
    }

    private long count(String sql, OffsetDateTime start, OffsetDateTime end) {
        Object result = entityManager.createNativeQuery(sql)
                .setParameter("start", start)
                .setParameter("end", end)
                .getSingleResult();
        return ((Number) result).longValue();
    }
}
