package com.qpaperqc.backend.web.dto;

import java.util.UUID;

public record PlatformLoginResponse(String token, UUID adminId, String username) {
}
