package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record UserResponse(
        UUID userId,
        String username,
        String email,
        String role,
        boolean active,
        OffsetDateTime createdAt
) {
}
