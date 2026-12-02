package com.qpaperqc.backend.web.dto;

public record ConfirmResetRequest(String username, String code, String newPassword, String confirmPassword) {
}
