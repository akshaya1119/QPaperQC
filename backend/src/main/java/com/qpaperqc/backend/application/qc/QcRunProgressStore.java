package com.qpaperqc.backend.application.qc;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory tracker for QC runs currently executing in the background — one entry per run id,
 * replaced wholesale on every update (cheap, and avoids any partial-write races between the
 * background rule loop and a concurrent polling request). Never persisted or evicted: run volume
 * is low (a manual, one-at-a-time admin action), so unbounded retention for the life of the process
 * is a non-issue at this app's scale — simpler than adding a TTL for no real benefit.
 *
 * <p>Each entry also privately tracks when the currently-running rule started, purely to compute
 * that rule's duration once it finishes — not exposed on {@link QcRunProgress} itself.
 */
@Component
public class QcRunProgressStore {

    private record RunState(QcRunProgress progress, OffsetDateTime currentRuleStartedAt) {
    }

    private final Map<UUID, RunState> byRunId = new ConcurrentHashMap<>();

    public void start(UUID runId, List<String> ruleNames) {
        OffsetDateTime now = OffsetDateTime.now();
        QcRunProgress progress = new QcRunProgress(
                runId, "RUNNING", now, List.of(), List.copyOf(ruleNames), null, "Starting…", null, null);
        byRunId.put(runId, new RunState(progress, now));
    }

    public void ruleStarted(UUID runId, String ruleName) {
        OffsetDateTime now = OffsetDateTime.now();
        byRunId.computeIfPresent(runId, (id, state) -> {
            QcRunProgress p = state.progress();
            QcRunProgress updated = new QcRunProgress(runId, "RUNNING", p.startedAt(), p.completedRules(),
                    p.allRuleNames(), ruleName, "Starting " + ruleName + "…", null, null);
            return new RunState(updated, now);
        });
    }

    public void phase(UUID runId, String phase) {
        byRunId.computeIfPresent(runId, (id, state) -> {
            QcRunProgress p = state.progress();
            QcRunProgress updated = new QcRunProgress(runId, p.status(), p.startedAt(), p.completedRules(),
                    p.allRuleNames(), p.currentRuleName(), phase, null, null);
            return new RunState(updated, state.currentRuleStartedAt());
        });
    }

    public void ruleCompleted(UUID runId, String ruleName, int errorCount) {
        byRunId.computeIfPresent(runId, (id, state) -> {
            QcRunProgress p = state.progress();
            long durationMs = Duration.between(state.currentRuleStartedAt(), OffsetDateTime.now()).toMillis();
            List<QcCompletedRuleInfo> completed = new ArrayList<>(p.completedRules());
            completed.add(new QcCompletedRuleInfo(ruleName, durationMs, errorCount));
            QcRunProgress updated = new QcRunProgress(runId, "RUNNING", p.startedAt(), completed,
                    p.allRuleNames(), null, null, null, null);
            return new RunState(updated, state.currentRuleStartedAt());
        });
    }

    public void completed(UUID runId) {
        byRunId.computeIfPresent(runId, (id, state) -> {
            QcRunProgress p = state.progress();
            long totalMs = Duration.between(p.startedAt(), OffsetDateTime.now()).toMillis();
            QcRunProgress updated = new QcRunProgress(runId, "COMPLETED", p.startedAt(), p.completedRules(),
                    p.allRuleNames(), null, null, totalMs, null);
            return new RunState(updated, state.currentRuleStartedAt());
        });
    }

    public void failed(UUID runId, String message) {
        byRunId.computeIfPresent(runId, (id, state) -> {
            QcRunProgress p = state.progress();
            long totalMs = Duration.between(p.startedAt(), OffsetDateTime.now()).toMillis();
            QcRunProgress updated = new QcRunProgress(runId, "FAILED", p.startedAt(), p.completedRules(),
                    p.allRuleNames(), p.currentRuleName(), null, totalMs, message);
            return new RunState(updated, state.currentRuleStartedAt());
        });
    }

    public Optional<QcRunProgress> get(UUID runId) {
        return Optional.ofNullable(byRunId.get(runId)).map(RunState::progress);
    }
}
