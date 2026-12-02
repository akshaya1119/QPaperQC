package com.qpaperqc.backend.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.time.LocalDate;

public record UpdateTenantRequest(
        @NotBlank String tenantName,
        LocalDate startDate,
        LocalDate endDate,
        @Pattern(regexp = "ACTIVE|INACTIVE|SUSPENDED") String status
) {
}
