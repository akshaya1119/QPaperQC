package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;

import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reference keys (S1, S2, …) that tie each AI finding back to the exact question it was sent with.
 * The printed question number can't do this: it was read from handwriting and can be wrong or
 * repeated — on 5017.pdf Q50 was read as "10", so matching by number put the real Q10's
 * corrections on the other "10" and gave the real Q10 none. Keys are unique within one AI call, so
 * a finding always lands on the question it was about, and fixing a number later in Paper QC never
 * makes earlier findings point at the wrong question.
 */
final class QcQuestionKeys {

    private static final Pattern KEY = Pattern.compile("S(\\d+)");

    private final Map<String, ExtractedQuestion> byKey = new HashMap<>();
    private final Map<ExtractedQuestion, String> keyOf = new IdentityHashMap<>();

    private QcQuestionKeys() {
    }

    static QcQuestionKeys of(List<ExtractedQuestion> questions) {
        QcQuestionKeys keys = new QcQuestionKeys();
        for (int i = 0; i < questions.size(); i++) {
            String key = "S" + (i + 1);
            keys.byKey.put(key, questions.get(i));
            keys.keyOf.put(questions.get(i), key);
        }
        return keys;
    }

    String keyOf(ExtractedQuestion question) {
        return keyOf.get(question);
    }

    /**
     * The question a reported key names, or null. Tolerates brackets, spaces and case ("[s12]"),
     * but never a bare number — that would be the printed number, the very thing keys replace.
     */
    ExtractedQuestion find(String reported) {
        if (reported == null) {
            return null;
        }
        Matcher matcher = KEY.matcher(reported.replaceAll("[\\s\\[\\]]", "").toUpperCase(java.util.Locale.ROOT));
        return matcher.matches() ? byKey.get("S" + Integer.parseInt(matcher.group(1))) : null;
    }
}
