package com.qpaperqc.backend.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDate;

public record SessionMasterRequest(
        @NotBlank String sessionName,
        @NotNull LocalDate startDate,
        @NotNull LocalDate endDate
) {
}
