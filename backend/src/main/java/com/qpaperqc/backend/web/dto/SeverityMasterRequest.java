package com.qpaperqc.backend.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record SeverityMasterRequest(
        @NotBlank String severityName,
        @NotNull Integer rank
) {
}
