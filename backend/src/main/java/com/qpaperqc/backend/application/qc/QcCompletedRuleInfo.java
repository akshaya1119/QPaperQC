package com.qpaperqc.backend.application.qc;

/** One finished rule's outcome within a run in progress — how long it took and how many errors it found. */
public record QcCompletedRuleInfo(String ruleName, long durationMs, int errorCount) {
}
