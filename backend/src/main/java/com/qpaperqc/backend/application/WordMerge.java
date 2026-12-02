package com.qpaperqc.backend.application;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Applies just the words a correction changes to text that has changed since the error was found.
 * <p>Two errors on one question each quote the whole question and rewrite all of it: "School
 * management demand a primary teached…" → "…demands…" and → "…teacher…". Once the first is
 * written in, the second's quote no longer matches; writing its whole sentence would undo the first.
 * Instead the words it changes ("teached" → "teacher") are found in the current text by the words
 * around them and changed there, leaving everything else as it now is.
 * <p>A change is made only where it can be placed exactly once; a change already present is skipped.
 * If any change cannot be placed, nothing is changed (null) — the reviewer edits by hand.
 */
final class WordMerge {

    private static final Pattern WORD = Pattern.compile("\\S+");
    private static final int MAX_CONTEXT = 2;

    private WordMerge() {
    }

    /** {@code current} with the word changes from {@code original} → {@code corrected}; null if they can't all be placed. */
    static String apply(String original, String corrected, String current) {
        if (original == null || corrected == null || current == null) {
            return null;
        }
        List<String> from = words(original);
        List<String> to = words(corrected);
        List<int[]> spans = spans(current);
        List<String> now = new ArrayList<>();
        for (int[] span : spans) {
            now.add(current.substring(span[0], span[1]));
        }

        List<int[]> hunks = hunks(from, to); // [fromStart, fromEnd, toStart, toEnd]
        if (hunks.isEmpty()) {
            return null;
        }
        List<Object[]> edits = new ArrayList<>(); // [startChar, endChar, replacement]
        for (int[] h : hunks) {
            List<String> oldWords = from.subList(h[0], h[1]);
            List<String> newWords = to.subList(h[2], h[3]);
            Object[] edit = null;
            boolean alreadyDone = false;
            for (int context = MAX_CONTEXT; context >= 0 && edit == null && !alreadyDone; context--) {
                List<String> before = from.subList(Math.max(0, h[0] - context), h[0]);
                List<String> after = from.subList(h[1], Math.min(from.size(), h[1] + context));
                if (oldWords.isEmpty() && before.isEmpty() && after.isEmpty()) {
                    continue; // an insertion needs a word to place it by
                }
                int at = findOnce(now, concat(before, oldWords, after));
                if (at >= 0) {
                    edit = edit(current, spans, at + before.size(), oldWords.size(), newWords, before.isEmpty());
                } else if (findOnce(now, concat(before, newWords, after)) >= 0) {
                    alreadyDone = true; // e.g. the other correction made this change already
                }
            }
            if (edit == null && !alreadyDone) {
                return null;
            }
            if (edit != null) {
                edits.add(edit);
            }
        }
        if (edits.isEmpty()) {
            return current; // every change is already there
        }
        edits.sort((a, b) -> Integer.compare((int) b[0], (int) a[0]));
        StringBuilder out = new StringBuilder(current);
        int lastStart = Integer.MAX_VALUE;
        for (Object[] e : edits) {
            if ((int) e[1] > lastStart) {
                return null; // two changes overlap — leave it to the reviewer
            }
            out.replace((int) e[0], (int) e[1], (String) e[2]);
            lastStart = (int) e[0];
        }
        return out.toString();
    }

    /** The character range to replace for words [first, first+count) of the current text. */
    private static Object[] edit(String current, List<int[]> spans, int first, int count, List<String> newWords,
                                 boolean noWordBefore) {
        String replacement = String.join(" ", newWords);
        if (count > 0) {
            int start = spans.get(first)[0];
            int end = spans.get(first + count - 1)[1];
            if (replacement.isEmpty()) {
                // A deletion takes one neighbouring space with it.
                if (end < current.length() && current.charAt(end) == ' ') {
                    end++;
                } else if (start > 0 && current.charAt(start - 1) == ' ') {
                    start--;
                }
            }
            return new Object[] {start, end, replacement};
        }
        // An insertion: after the word before it, else before the word after it.
        if (!noWordBefore) {
            int end = spans.get(first - 1)[1];
            return new Object[] {end, end, " " + replacement};
        }
        int start = spans.get(first)[0];
        return new Object[] {start, start, replacement + " "};
    }

    /** The changed runs between two word lists (longest common subsequence). */
    private static List<int[]> hunks(List<String> a, List<String> b) {
        int n = a.size();
        int m = b.size();
        int[][] lcs = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--) {
            for (int j = m - 1; j >= 0; j--) {
                lcs[i][j] = a.get(i).equals(b.get(j)) ? lcs[i + 1][j + 1] + 1 : Math.max(lcs[i + 1][j], lcs[i][j + 1]);
            }
        }
        List<int[]> hunks = new ArrayList<>();
        int i = 0;
        int j = 0;
        int hi = -1;
        int hj = -1;
        while (i < n || j < m) {
            if (i < n && j < m && a.get(i).equals(b.get(j))) {
                if (hi >= 0) {
                    hunks.add(new int[] {hi, i, hj, j});
                    hi = -1;
                }
                i++;
                j++;
                continue;
            }
            if (hi < 0) {
                hi = i;
                hj = j;
            }
            if (j < m && (i >= n || lcs[i][j + 1] >= lcs[i + 1][j])) {
                j++;
            } else {
                i++;
            }
        }
        if (hi >= 0) {
            hunks.add(new int[] {hi, i, hj, j});
        }
        return hunks;
    }

    /** Where {@code pattern} occurs in {@code words} — only if exactly once, else -1. */
    private static int findOnce(List<String> words, List<String> pattern) {
        if (pattern.isEmpty()) {
            return -1;
        }
        int found = -1;
        for (int i = 0; i + pattern.size() <= words.size(); i++) {
            if (words.subList(i, i + pattern.size()).equals(pattern)) {
                if (found >= 0) {
                    return -1;
                }
                found = i;
            }
        }
        return found;
    }

    private static List<String> concat(List<String> a, List<String> b, List<String> c) {
        List<String> all = new ArrayList<>(a);
        all.addAll(b);
        all.addAll(c);
        return all;
    }

    private static List<String> words(String text) {
        List<String> words = new ArrayList<>();
        Matcher m = WORD.matcher(text);
        while (m.find()) {
            words.add(m.group());
        }
        return words;
    }

    private static List<int[]> spans(String text) {
        List<int[]> spans = new ArrayList<>();
        Matcher m = WORD.matcher(text);
        while (m.find()) {
            spans.add(new int[] {m.start(), m.end()});
        }
        return spans;
    }
}
