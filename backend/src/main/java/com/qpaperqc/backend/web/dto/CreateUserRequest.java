package com.qpaperqc.backend.web.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateUserRequest(
        @NotBlank String username,
        @NotBlank @Email String email,
        @NotBlank @Size(min = 8) String password,
        @Pattern(regexp = "ADMINISTRATOR|OPERATOR|REVIEWER|MANAGEMENT") String role
) {
}
