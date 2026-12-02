package com.qpaperqc.backend.application;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QcLockServiceTest {

    private Instant now = Instant.parse("2026-11-03T10:00:00Z");
    private final QcLockService locks = new QcLockService(new Clock() {
        @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    });

    @Test
    void secondPersonIsBlockedUntilTheFirstLeaves() {
        assertTrue(locks.acquire("PM-1", "asha", "Paper QC", false).held());
        QcLockService.Result ravi = locks.acquire("PM-1", "ravi", "Question QC", false);
        assertFalse(ravi.held());
        assertEquals("asha", ravi.holder().username());
        assertEquals("Paper QC", ravi.holder().screen());
        assertThrows(IllegalStateException.class, () -> locks.requireNotHeldByOther("PM-1", "ravi"));
        locks.requireNotHeldByOther("PM-1", "asha");

        locks.release("PM-1", "ravi"); // not his to release
        assertFalse(locks.acquire("PM-1", "ravi", "Question QC", false).held());
        locks.release("PM-1", "asha");
        assertTrue(locks.acquire("PM-1", "ravi", "Question QC", false).held());
    }

    @Test
    void holdLapsesWhenNotRenewedAndRenewalKeepsTheStartTime() {
        Instant start = now;
        locks.acquire("PM-1", "asha", "Question QC", false);
        now = now.plus(Duration.ofSeconds(60));
        assertEquals(start, locks.acquire("PM-1", "asha", "Question QC", false).holder().since());
        now = now.plus(Duration.ofSeconds(80));
        assertFalse(locks.acquire("PM-1", "ravi", "Paper QC", false).held()); // renewed 80 s ago: still hers
        now = now.plus(Duration.ofSeconds(20));
        assertTrue(locks.acquire("PM-1", "ravi", "Paper QC", false).held()); // 100 s: lapsed
    }

    @Test
    void takeOverReplacesTheHolder() {
        locks.acquire("PM-1", "asha", "Paper QC", false);
        assertTrue(locks.acquire("PM-1", "admin", "Paper QC", true).held());
        assertEquals("admin", locks.holder("PM-1").orElseThrow().username());
        assertFalse(locks.acquire("PM-1", "asha", "Paper QC", false).held());
    }
}
