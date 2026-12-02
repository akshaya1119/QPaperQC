package com.qpaperqc.backend.application.qc;

/**
 * Enforces "the AI never invents content" in code, not just in the prompt: a suggested correction
 * must be a correction of the text actually on the page. When it shares too little with the
 * original it is a rewrite — on 5017.pdf Q68 the Grammar check replaced garbled, misread lyrics
 * with a different song (an earlier run had correctly refused), and that suggestion was one click
 * from being accepted into the paper. Such a finding is saved as "Unreadable — check against scan"
 * with no suggested correction. The AI's text is kept only as a labelled guess (in the error's
 * expected value): nothing writes it into the question unless a person chooses "Use guess — I checked
 * the scan" or types the correction (user's choice, 2026-11-07), and bulk accepts skip it.
 */
final class QcSuggestionGuard {

    static final String UNREADABLE_CATEGORY = "UNREADABLE";
    static final String UNREADABLE_DESCRIPTION = "Unreadable — check against scan. The text may have been misread "
            + "from handwriting, so there is no suggested correction.";

    /** The description, with the AI's guess (if any) labelled as one. */
    static String unreadableDescription(String guess) {
        return guess == null || guess.isBlank() ? UNREADABLE_DESCRIPTION
                : UNREADABLE_DESCRIPTION + " AI's guess (not checked): " + guess.strip();
    }

    /** Up to this many characters may change regardless of length — a short word fixed ("teh" → "the"). */
    private static final int SMALL_EDIT = 3;
    /** Otherwise at least this share of the text must stay the same. */
    private static final double MIN_SIMILARITY = 0.6;

    private QcSuggestionGuard() {
    }

    /** True when {@code suggestion} replaces {@code original} instead of correcting it. */
    static boolean isRewrite(String original, String suggestion) {
        if (original == null || suggestion == null || suggestion.isBlank()) {
            return false;
        }
        int[] a = original.strip().codePoints().toArray();
        int[] b = suggestion.strip().codePoints().toArray();
        int distance = editDistance(a, b);
        if (distance <= SMALL_EDIT) {
            return false;
        }
        int longer = Math.max(a.length, b.length);
        return 1.0 - (double) distance / longer < MIN_SIMILARITY;
    }

    private static int editDistance(int[] a, int[] b) {
        int[] previous = new int[b.length + 1];
        int[] current = new int[b.length + 1];
        for (int j = 0; j <= b.length; j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= a.length; i++) {
            current[0] = i;
            for (int j = 1; j <= b.length; j++) {
                int substitution = previous[j - 1] + (a[i - 1] == b[j - 1] ? 0 : 1);
                current[j] = Math.min(substitution, Math.min(previous[j], current[j - 1]) + 1);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[b.length];
    }
}
