package com.qpaperqc.backend.web.dto;

public record ChangePasswordRequest(String currentPassword, String newPassword) {
}
