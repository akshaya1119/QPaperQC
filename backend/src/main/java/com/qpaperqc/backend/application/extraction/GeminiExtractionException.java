package com.qpaperqc.backend.application.extraction;

/** A hard, non-retryable (or retries-exhausted) extraction failure — surfaced, never swallowed. */
public class GeminiExtractionException extends RuntimeException {

    public GeminiExtractionException(String message) {
        super(message);
    }

    public GeminiExtractionException(String message, Throwable cause) {
        super(message, cause);
    }
}
