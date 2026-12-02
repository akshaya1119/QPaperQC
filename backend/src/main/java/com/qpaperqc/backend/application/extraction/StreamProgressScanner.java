package com.qpaperqc.backend.application.extraction;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads progress signals out of a still-streaming (so not yet parseable) extraction JSON response:
 * the highest {@code "page"} value seen so far and how many question objects have started. Purely
 * a progress-bar heuristic — the authoritative rows still come from parsing the complete response.
 *
 * <p>Scans incrementally (each pattern resumes from where its last match ended), so a growing
 * response costs O(n) overall rather than rescanning the whole buffer on every streamed fragment.
 * A key split across two fragments is simply not matched yet — the next scan starts before it.
 */
final class StreamProgressScanner {

    // Requires the terminating ',' or '}' so a number split across fragments ("1" then "2") isn't
    // read early as 1. "page" is ordered after question/options in the response schema, so a
    // page value only appears once that question has been fully transcribed.
    private static final Pattern PAGE = Pattern.compile("\"page\"\\s*:\\s*(\\d{1,5})\\s*[,}]");
    private static final Pattern QUESTION = Pattern.compile("\"questionNumber\"\\s*:");

    private int pageScanFrom;
    private int questionScanFrom;
    private int highestPage;
    private int questionCount;

    /** Returns true if either signal changed since the previous call. */
    boolean scan(CharSequence text) {
        int previousPage = highestPage;
        int previousCount = questionCount;

        Matcher page = PAGE.matcher(text).region(pageScanFrom, text.length());
        while (page.find()) {
            highestPage = Math.max(highestPage, Integer.parseInt(page.group(1)));
            pageScanFrom = page.end();
        }

        Matcher question = QUESTION.matcher(text).region(questionScanFrom, text.length());
        while (question.find()) {
            questionCount++;
            questionScanFrom = question.end();
        }

        return highestPage != previousPage || questionCount != previousCount;
    }

    int highestPage() {
        return highestPage;
    }

    int questionCount() {
        return questionCount;
    }
}
