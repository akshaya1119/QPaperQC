package com.qpaperqc.backend.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record PaperConfigMasterRequest(
        @NotBlank String code,
        @NotBlank String configName,
        @NotNull @Positive Integer numberOfQuestions,
        @NotNull @Positive Integer numberOfOptions,
        @NotBlank String paperType,
        String field1,
        String field2
) {
}
