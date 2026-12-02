package com.qpaperqc.backend.application.extraction;

/**
 * The question number as it is saved: the printed number without the full stop or comma written
 * around it ("1." → "1", "3," → "3"). Punctuation inside a label is kept ("प्र.१ अ) 2." → "प्र.१ अ) 2").
 */
public final class QuestionNumberText {

    private QuestionNumberText() {
    }

    public static String clean(String number) {
        if (number == null) {
            return null;
        }
        String cleaned = number.strip().replaceAll("^[\\s.,]+|[\\s.,]+$", "");
        // A number that is nothing but punctuation stays as it was, rather than becoming blank.
        return cleaned.isEmpty() ? number.strip() : cleaned;
    }
}
