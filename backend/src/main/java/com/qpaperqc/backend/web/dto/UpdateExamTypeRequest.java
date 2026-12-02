package com.qpaperqc.backend.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

public record UpdateExamTypeRequest(
        @NotBlank String examTypeName,
        @NotNull @Positive Integer durationMinutes,
        @NotBlank String markingScheme,
        @Pattern(regexp = "Y|N") String negativeMarking
) {
}
