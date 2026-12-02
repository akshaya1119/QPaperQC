package com.qpaperqc.backend.web.dto;

import jakarta.validation.constraints.NotBlank;

public record SubjectMasterRequest(
        @NotBlank String subjectName
) {
}
