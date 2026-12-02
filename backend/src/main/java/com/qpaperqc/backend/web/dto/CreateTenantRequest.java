package com.qpaperqc.backend.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;

import java.time.LocalDate;

public record CreateTenantRequest(
        @NotBlank String tenantName,
        @NotBlank String dbHost,
        @Positive int dbPort,
        @NotBlank String dbName,
        @NotBlank String dbUsername,
        @NotBlank String dbPassword,
        LocalDate startDate,
        LocalDate endDate
) {
}
