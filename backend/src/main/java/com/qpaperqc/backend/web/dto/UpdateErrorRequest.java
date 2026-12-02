package com.qpaperqc.backend.web.dto;

public record UpdateErrorRequest(
        String status,
        String suggestedCorrection
) {
}
