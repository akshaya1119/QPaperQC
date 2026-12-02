package com.qpaperqc.backend.application.extraction;

/**
 * Brace/bracket-balanced text scanning for cleaning up and recovering from truncated Gemini JSON
 * responses. See question-extractor.md §6 step 4 and §7 ("Partial-JSON recovery"). Deliberately
 * string-literal-aware (respects {@code \"} escapes) rather than a naive indexOf/lastIndexOf,
 * which breaks the moment a question's text itself contains a literal {@code {} or [] } character.
 */
public final class JsonBraceScanner {

    private JsonBraceScanner() {
    }

    /**
     * Strips ```json fences, scans to the first {@code {} or [] }, then walks forward tracking
     * nesting depth until it returns to zero. Returns the balanced slice, or — if the text is cut
     * off mid-structure — everything from the start of the JSON onward (truncated, unbalanced).
     */
    public static String extractBalancedJson(String raw) {
        String text = stripCodeFences(raw);

        int start = -1;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '{' || c == '[') {
                start = i;
                break;
            }
        }
        if (start < 0) {
            return text.trim();
        }

        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{' || c == '[') {
                depth++;
            } else if (c == '}' || c == ']') {
                depth--;
                if (depth == 0) {
                    return text.substring(start, i + 1);
                }
            }
        }

        // Never returned to depth 0 — cut off mid-structure. Hand back what we have; the caller's
        // JSON parse will fail and truncation recovery (recoverPartialQuestionsJson) takes over.
        return text.substring(start);
    }

    private static String stripCodeFences(String raw) {
        String text = raw.strip();
        if (text.startsWith("```")) {
            int firstNewline = text.indexOf('\n');
            text = firstNewline >= 0 ? text.substring(firstNewline + 1) : text.substring(3);
        }
        if (text.endsWith("```")) {
            text = text.substring(0, text.length() - 3);
        }
        return text.strip();
    }

    /**
     * Recovers a usable {@code {"questions":[...]}} payload from a response whose JSON was cut off
     * mid-object. Finds the "questions" array, walks its elements tracking depth (reset to 0 at the
     * array's own nesting level), and remembers the end index of the last fully-closed question
     * object. Discards everything after that (a partial object-in-progress), closes the array/object,
     * and returns the truncated-but-valid JSON. If no complete object is found, returns an empty list
     * rather than raising — "this chunk yielded 0 questions" is a correct, non-error outcome.
     */
    public static String recoverPartialQuestionsJson(String raw) {
        String empty = "{\"questions\":[]}";

        int arrayStart = findQuestionsArrayStart(raw);
        if (arrayStart < 0) {
            return empty;
        }

        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        int lastCompleteObjectEnd = -1;

        for (int i = arrayStart; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{' || c == '[') {
                depth++;
            } else if (c == '}' || c == ']') {
                depth--;
                if (depth == 0 && c == '}') {
                    lastCompleteObjectEnd = i;
                }
            }
        }

        if (lastCompleteObjectEnd < 0) {
            return empty;
        }

        return "{\"questions\":[" + raw.substring(arrayStart, lastCompleteObjectEnd + 1) + "]}";
    }

    /** Returns the index just after the "questions" array's opening '[', or -1 if not found. */
    private static int findQuestionsArrayStart(String raw) {
        int keyIndex = raw.indexOf("\"questions\"");
        if (keyIndex < 0) {
            return -1;
        }
        int bracket = raw.indexOf('[', keyIndex);
        return bracket < 0 ? -1 : bracket + 1;
    }

    private static final java.util.regex.Pattern ARRAY_PROPERTY =
            java.util.regex.Pattern.compile("\"(\\w+)\"\\s*:\\s*\\[");

    /**
     * Same recovery as {@link #recoverPartialQuestionsJson}, generalized for any {@code
     * {"someKey":[...]}}-shaped QC response instead of assuming the key is literally
     * {@code "questions"} — every batched QC rule call (findings/duplicatePairs/duplicates/
     * offTopic) has exactly one top-level array, so the first {@code "key":[} found in the raw
     * text is that array, whatever it's called. Returns {@code {}} if no array property is found
     * at all (e.g. the response was cut off before any key was even written).
     */
    public static String recoverPartialArrayJson(String raw) {
        String text = stripCodeFences(raw);
        java.util.regex.Matcher matcher = ARRAY_PROPERTY.matcher(text);
        if (!matcher.find()) {
            return "{}";
        }
        String key = matcher.group(1);
        int arrayStart = matcher.end();
        String empty = "{\"" + key + "\":[]}";

        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        int lastCompleteElementEnd = -1;

        for (int i = arrayStart; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{' || c == '[') {
                depth++;
            } else if (c == '}' || c == ']') {
                depth--;
                if (depth == 0 && c == '}') {
                    lastCompleteElementEnd = i;
                }
            }
        }

        if (lastCompleteElementEnd < 0) {
            return empty;
        }
        return "{\"" + key + "\":[" + text.substring(arrayStart, lastCompleteElementEnd + 1) + "]}";
    }
}
