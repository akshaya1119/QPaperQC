package com.qpaperqc.backend.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record ProgramMasterRequest(
        @NotBlank String programCode,
        @NotBlank String programName,
        @NotNull UUID groupId,
        @NotNull UUID sessionId,
        @NotNull UUID examTypeId
) {
}
