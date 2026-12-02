package com.qpaperqc.backend.web.dto;

import jakarta.validation.constraints.NotBlank;

public record ExamTypeNameRequest(
        @NotBlank String name
) {
}
