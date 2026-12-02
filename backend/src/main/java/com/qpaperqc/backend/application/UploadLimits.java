package com.qpaperqc.backend.application;

/**
 * Per-upload size limits. The servlet-wide multipart ceiling (spring.servlet.multipart.*) is set to
 * the largest upload any screen accepts — the Compress PDF utility — so every other upload must
 * enforce its own, smaller limit explicitly here rather than relying on that ceiling.
 */
public final class UploadLimits {

    /** Manuscripts and the files processed alongside them (question-extractor.md §3). */
    public static final long MANUSCRIPT_MAX_BYTES = 40L * 1024 * 1024;

    /** The Utility → Compress PDF tool, which exists precisely to shrink files over the manuscript limit. */
    public static final long COMPRESS_PDF_MAX_BYTES = 100L * 1024 * 1024;

    private UploadLimits() {
    }

    /** Thrown when an upload is over its limit — reported as HTTP 413 "Maximum File Size Exceeded". */
    public static class FileTooLargeException extends RuntimeException {
        public FileTooLargeException(long maxBytes) {
            super("Maximum File Size Exceeded — the limit is " + (maxBytes / (1024 * 1024)) + " MB.");
        }
    }

    public static void requireAtMost(long sizeBytes, long maxBytes) {
        if (sizeBytes > maxBytes) {
            throw new FileTooLargeException(maxBytes);
        }
    }
}
