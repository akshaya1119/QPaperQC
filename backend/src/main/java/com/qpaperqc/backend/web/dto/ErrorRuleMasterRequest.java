package com.qpaperqc.backend.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record ErrorRuleMasterRequest(
        @NotBlank String ruleName,
        String description,
        UUID severityId,
        @NotNull Integer displayOrder
) {
}
