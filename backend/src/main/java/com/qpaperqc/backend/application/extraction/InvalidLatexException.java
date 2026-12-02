package com.qpaperqc.backend.application.extraction;

/** Distinguishable failure type for malformed LaTeX the typesetting engine can't parse — a data
 *  error, not a system error (excel-generator.md §3.4) — so callers can catch it specifically
 *  and fall back to plain text rather than failing the whole workbook build. */
public class InvalidLatexException extends RuntimeException {

    public InvalidLatexException(String message, Throwable cause) {
        super(message, cause);
    }
}
