package com.qpaperqc.backend.application.ai;

import java.util.regex.Pattern;

/**
 * Error text that came back from the AI service is shown to users (e.g. as a manuscript's failure
 * reason). The service's own wording can name the engine, its models and its web address; the
 * product doesn't reveal which AI engine it uses, so those names are replaced before the text is
 * shown. The callers log the original text for troubleshooting.
 */
public final class AiServiceMessages {

    private static final Pattern URL = Pattern.compile("https?://\\S+", Pattern.CASE_INSENSITIVE);
    private static final Pattern MODEL_PATH = Pattern.compile("models/[\\w.\\-:]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern ENGINE_NAMES = Pattern.compile(
            "\\b(?:gemini[\\w.\\-]*|google(?:\\s+ai)?|googleapis(?:\\.com)?|generativelanguage[\\w.\\-]*|vertex(?:\\s+ai)?|bard)\\b",
            Pattern.CASE_INSENSITIVE);

    private AiServiceMessages() {
    }

    /** {@code message} with engine, model and address names replaced by neutral words. */
    public static String neutral(String message) {
        if (message == null) {
            return null;
        }
        String out = URL.matcher(message).replaceAll("the AI service");
        out = MODEL_PATH.matcher(out).replaceAll("the AI model");
        out = ENGINE_NAMES.matcher(out).replaceAll("AI");
        return out;
    }
}
