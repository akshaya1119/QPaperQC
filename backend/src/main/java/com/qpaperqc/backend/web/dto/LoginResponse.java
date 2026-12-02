package com.qpaperqc.backend.web.dto;

import java.util.UUID;

public record LoginResponse(String token, String role, UUID tenantId, UUID userId) {
}
