package com.qpaperqc.backend.application;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertThrows;

class DashboardServiceTest {

    private final DashboardService service = new DashboardService();

    @Test
    void refusesBadRanges() {
        LocalDate day = LocalDate.of(2026, 11, 3);
        assertThrows(IllegalArgumentException.class, () -> service.summary(null, day));
        assertThrows(IllegalArgumentException.class, () -> service.summary(day, day.minusDays(1)));
        assertThrows(IllegalArgumentException.class, () -> service.summary(day.minusYears(2), day));
    }
}
