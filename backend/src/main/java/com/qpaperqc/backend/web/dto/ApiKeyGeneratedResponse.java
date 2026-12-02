package com.qpaperqc.backend.web.dto;

/** {@code apiKey} is the plaintext key — shown exactly once, never retrievable again afterward. */
public record ApiKeyGeneratedResponse(String apiKey, String label) {
}
