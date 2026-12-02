package com.qpaperqc.backend.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

public record UpdateUserRequest(
        @NotBlank String username,
        @NotBlank @Email String email,
        @Pattern(regexp = "ADMINISTRATOR|OPERATOR|REVIEWER|MANAGEMENT") String role,
        boolean active
) {
}
