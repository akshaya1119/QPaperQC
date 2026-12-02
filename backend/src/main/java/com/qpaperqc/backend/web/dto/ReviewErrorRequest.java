package com.qpaperqc.backend.web.dto;

/** Question QC's review of one error. {@code applyToQuestion}: when it ends up FIXED, also write the
 * correction into the question text. */
public record ReviewErrorRequest(String status, String suggestedCorrection, boolean applyToQuestion) {
}
