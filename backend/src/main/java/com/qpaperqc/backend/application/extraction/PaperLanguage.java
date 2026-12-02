package com.qpaperqc.backend.application.extraction;

public enum PaperLanguage {
    ENGLISH("English Only"),
    HINDI("Hindi Only"),
    MARATHI("Marathi Only"),
    GUJARATI("Gujarati Only"),
    BILINGUAL("Bilingual / mixed languages");

    private final String displayName;

    PaperLanguage(String displayName) {
        this.displayName = displayName;
    }

    public String displayName() {
        return displayName;
    }

    /** Unrecognized/blank values fall back to ENGLISH rather than erroring — spec §3. */
    public static PaperLanguage fromValueOrDefault(String value) {
        if (value == null || value.isBlank()) {
            return ENGLISH;
        }
        try {
            return PaperLanguage.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            return ENGLISH;
        }
    }
}
