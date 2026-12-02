package com.qpaperqc.backend.application.qc;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Live progress snapshot for a QC run in flight, polled by the Error Processing screen. Deliberately
 * not persisted — this is ephemeral UI state, not audit data; {@code manuscript_qc_runs} and its
 * children remain the durable record of what actually ran and what it found.
 */
public record QcRunProgress(
        UUID runId,
        String status, // RUNNING | COMPLETED | FAILED
        OffsetDateTime startedAt,
        List<QcCompletedRuleInfo> completedRules,
        List<String> allRuleNames,
        String currentRuleName,
        String currentPhase,
        Long totalDurationMs, // set once status is COMPLETED or FAILED
        String errorMessage
) {
}
