package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Small parsing/grouping helpers shared by the numbering-related QC rule processors. This is
 * mechanical text handling (group by language, spot a non-numeric value), not rule-specific
 * comparison logic — sharing it doesn't reopen the "each rule owns its own logic" principle,
 * since no rule's actual pass/fail decision lives here.
 */
final class QcQuestionGrouping {

    private static final java.util.regex.Pattern INTEGER_PATTERN = java.util.regex.Pattern.compile("-?\\d+");

    private QcQuestionGrouping() {
    }

    static Map<String, List<ExtractedQuestion>> groupByLanguage(List<ExtractedQuestion> questions) {
        Map<String, List<ExtractedQuestion>> byLanguage = new LinkedHashMap<>();
        for (ExtractedQuestion q : questions) {
            String language = q.getLanguage() != null ? q.getLanguage() : "UNSPECIFIED";
            byLanguage.computeIfAbsent(language, key -> new ArrayList<>()).add(q);
        }
        return byLanguage;
    }

    /** Returns the raw (non-numeric) question-number strings, in encounter order; empty if every one parses cleanly. */
    static List<String> findNonNumeric(List<ExtractedQuestion> questions) {
        List<String> nonNumeric = new ArrayList<>();
        for (ExtractedQuestion q : questions) {
            String raw = q.getQuestionNumber();
            if (raw == null || !INTEGER_PATTERN.matcher(raw.trim()).matches()) {
                nonNumeric.add(raw);
            }
        }
        return nonNumeric;
    }
}
