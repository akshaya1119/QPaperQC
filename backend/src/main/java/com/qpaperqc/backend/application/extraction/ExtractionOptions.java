package com.qpaperqc.backend.application.extraction;

/**
 * Per-manuscript choices made at Receiving Manuscript that change how a paper is read:
 * {@code imageCapture} — crop each question's diagram; {@code sectioned} — a school-style paper in
 * sections (प्र.१ अ) / ब) …) whose instructions and labels must be captured.
 */
public record ExtractionOptions(boolean imageCapture, boolean sectioned) {
}
