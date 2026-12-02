package com.qpaperqc.backend.web.dto;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.UUID;

public record TenantResponse(
        UUID tenantId,
        String tenantName,
        String dbHost,
        int dbPort,
        String dbName,
        String dbUsername,
        LocalDate startDate,
        LocalDate endDate,
        String status,
        OffsetDateTime createdAt
) {
}
