package com.qpaperqc.backend.application;

/** Where a pinned option phrase must stay anchored among a question's options — currently only
 * LAST, per the Pinned Option Master (design spec §2.6's "Pinned Options" guardrail). Add more
 * constants here as they're needed; also widen the V23 migration's CHECK constraint to match. */
public enum PinnedOptionPosition {
    LAST
}
