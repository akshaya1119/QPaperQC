package com.qpaperqc.backend.web.dto;

import java.util.UUID;

public record CurrentUserResponse(String username, UUID tenantId, String role) {
}
