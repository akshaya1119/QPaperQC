package com.qpaperqc.backend.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public record PageCountMasterRequest(
        @NotNull @Positive Integer numberOfQuestions,
        @NotBlank String paperType,
        @NotNull @Positive Integer expectedPages,
        @Positive Integer questionsPerPage,
        String templateFilePathOneRow,
        String templateFilePathTwoRow,
        String pagePattern
) {
}
