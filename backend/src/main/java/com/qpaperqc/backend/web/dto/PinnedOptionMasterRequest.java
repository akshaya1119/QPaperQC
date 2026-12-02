package com.qpaperqc.backend.web.dto;

import jakarta.validation.constraints.NotBlank;

public record PinnedOptionMasterRequest(
        @NotBlank String optionText,
        @NotBlank String position,
        @NotBlank String language
) {
}
