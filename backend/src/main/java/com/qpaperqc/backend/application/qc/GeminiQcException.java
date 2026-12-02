package com.qpaperqc.backend.application.qc;

/** A hard, non-retryable (or retries-exhausted) QC detection call failure — surfaced, never swallowed. */
public class GeminiQcException extends RuntimeException {

    public GeminiQcException(String message) {
        super(message);
    }

    public GeminiQcException(String message, Throwable cause) {
        super(message, cause);
    }
}
