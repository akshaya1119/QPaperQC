package com.qpaperqc.backend.application.ai;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * Reports → AI Usage: what the AI calls in a date range used (tokens, as the AI service counted
 * them) and cost at list price, in US dollars — by day, by purpose and by manuscript. The range is
 * a From and a To date-and-time in India time, To not included (10:00 to 11:00 is exactly one hour),
 * so it can be lined up with the AI service's own billing periods.
 */
@Service
public class AiUsageReportService {

    private static final ZoneId INDIA = ZoneId.of("Asia/Kolkata");
    private static final int MAX_DAYS = 366;

    /** Tokens and cost of a group of calls. */
    public record Usage(long calls, long promptTokens, long cachedTokens, long outputTokens, long thinkingTokens,
                        long totalTokens, BigDecimal costUsd) {
    }

    public record DayRow(LocalDate day, Usage usage) {
    }

    public record PurposeRow(String purpose, Usage usage) {
    }

    public record ManuscriptRow(String transactionId, String manuscriptName, Usage usage) {
    }

    /** {@code models}: the models used, each with the list price applied (null when the price isn't known). */
    public record ModelRow(String model, Usage usage, AiUsageRecorder.Price price) {
    }

    public record Report(LocalDateTime from, LocalDateTime to, Usage total, List<ModelRow> models, List<DayRow> days,
                         List<PurposeRow> purposes, List<ManuscriptRow> manuscripts) {
    }

    private static final String SUMS = "COUNT(*), COALESCE(SUM(prompt_tokens),0), COALESCE(SUM(cached_tokens),0), "
            + "COALESCE(SUM(output_tokens),0), COALESCE(SUM(thinking_tokens),0), COALESCE(SUM(total_tokens),0), "
            + "COALESCE(SUM(cost_usd),0)";

    @PersistenceContext(unitName = "tenant")
    private EntityManager entityManager;

    @Transactional(readOnly = true)
    public Report report(LocalDateTime from, LocalDateTime to) {
        if (from == null || to == null) {
            throw new IllegalArgumentException("Choose a From and a To date and time.");
        }
        if (!to.isAfter(from)) {
            throw new IllegalArgumentException("The To time must be after the From time.");
        }
        if (from.plusDays(MAX_DAYS).isBefore(to)) {
            throw new IllegalArgumentException("Choose a range of at most a year.");
        }
        OffsetDateTime start = from.atZone(INDIA).toOffsetDateTime();
        OffsetDateTime end = to.atZone(INDIA).toOffsetDateTime();
        String range = " FROM ai_usage_log u WHERE u.used_at >= :start AND u.used_at < :end ";

        Usage total = usage((Object[]) query("SELECT " + SUMS + range, start, end).get(0), 0);

        List<ModelRow> models = query("SELECT u.model, " + SUMS + range + "GROUP BY u.model ORDER BY 8 DESC", start, end)
                .stream().map(r -> {
                    Object[] row = (Object[]) r;
                    return new ModelRow((String) row[0], usage(row, 1), AiUsageRecorder.priceFor((String) row[0]));
                }).toList();

        List<DayRow> days = query("SELECT CAST(u.used_at AT TIME ZONE 'Asia/Kolkata' AS date), " + SUMS + range
                + "GROUP BY 1 ORDER BY 1", start, end)
                .stream().map(r -> {
                    Object[] row = (Object[]) r;
                    return new DayRow(toLocalDate(row[0]), usage(row, 1));
                }).toList();

        List<PurposeRow> purposes = query("SELECT u.purpose, " + SUMS + range + "GROUP BY u.purpose ORDER BY 8 DESC",
                start, end)
                .stream().map(r -> {
                    Object[] row = (Object[]) r;
                    return new PurposeRow((String) row[0], usage(row, 1));
                }).toList();

        List<ManuscriptRow> manuscripts = query("SELECT u.transaction_id, MAX(t.original_file_name), " + SUMS
                + " FROM ai_usage_log u LEFT JOIN manuscript_processing_transactions t ON t.transaction_id = u.transaction_id"
                + " WHERE u.used_at >= :start AND u.used_at < :end"
                + " GROUP BY u.transaction_id ORDER BY 9 DESC LIMIT 500", start, end)
                .stream().map(r -> {
                    Object[] row = (Object[]) r;
                    return new ManuscriptRow((String) row[0], (String) row[1], usage(row, 2));
                }).toList();

        return new Report(from, to, total, models, days, purposes, manuscripts);
    }

    @SuppressWarnings("unchecked")
    private List<Object> query(String sql, OffsetDateTime start, OffsetDateTime end) {
        return entityManager.createNativeQuery(sql)
                .setParameter("start", start)
                .setParameter("end", end)
                .getResultList();
    }

    private static Usage usage(Object[] row, int at) {
        return new Usage(num(row[at]).longValue(), num(row[at + 1]).longValue(), num(row[at + 2]).longValue(),
                num(row[at + 3]).longValue(), num(row[at + 4]).longValue(), num(row[at + 5]).longValue(),
                new BigDecimal(num(row[at + 6]).toString()));
    }

    private static Number num(Object value) {
        return value == null ? 0 : (Number) value;
    }

    private static LocalDate toLocalDate(Object value) {
        return value instanceof java.sql.Date d ? d.toLocalDate() : (LocalDate) value;
    }
}
