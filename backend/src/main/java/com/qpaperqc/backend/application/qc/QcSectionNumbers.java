package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.application.extraction.ExtractionConsistencyCheck;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Question numbers on a sectioned paper ("प्र.१ अ) 1", "प्र.२ ब) ३"): every section numbers from the
 * start again, so the numbering rules check each section on its own. Indian-script digits count as
 * their value.
 */
final class QcSectionNumbers {

    /** A question's section ("" when unsectioned) and its number. */
    record Numbered(String section, int number, ExtractedQuestion question) {
    }

    private QcSectionNumbers() {
    }

    /** True when the paper's numbers carry section labels. */
    static boolean isSectioned(List<ExtractedQuestion> questions) {
        return questions.stream().anyMatch(q -> ExtractionConsistencyCheck.numberKey(q.getQuestionNumber()).contains("#"));
    }

    /** The questions grouped by section, in paper order; questions whose number can't be read are skipped. */
    static Map<String, List<Numbered>> bySection(List<ExtractedQuestion> questions) {
        Map<String, List<Numbered>> sections = new LinkedHashMap<>();
        for (ExtractedQuestion q : questions) {
            Object[] parsed = ExtractionConsistencyCheck.sectionAndNumber(ExtractionConsistencyCheck.numberKey(q.getQuestionNumber()));
            if (parsed != null) {
                sections.computeIfAbsent((String) parsed[0], k -> new ArrayList<>())
                        .add(new Numbered((String) parsed[0], (Integer) parsed[1], q));
            }
        }
        return sections;
    }

    /** The label as printed for a section, e.g. "प्र.१ अ)" — taken from its first question. */
    static String label(List<Numbered> section) {
        String number = section.get(0).question().getQuestionNumber().trim();
        return number.replaceAll("\\s*\\S+$", "");
    }

    /** Repeats and gaps within each section. */
    static List<DetectedQcError> sequenceErrors(List<ExtractedQuestion> questions, String language) {
        List<DetectedQcError> errors = new ArrayList<>();
        for (List<Numbered> section : bySection(questions).values()) {
            String label = label(section);
            TreeMap<Integer, List<Numbered>> byNumber = new TreeMap<>();
            section.forEach(n -> byNumber.computeIfAbsent(n.number(), k -> new ArrayList<>()).add(n));
            for (List<Numbered> same : byNumber.values()) {
                for (int i = 1; i < same.size(); i++) {
                    ExtractedQuestion current = same.get(i).question();
                    errors.add(DetectedQcError.duplicate(current.getQuestionNumber(), current.getId(),
                            same.get(0).question().getId(), language,
                            "Duplicate number in section " + label + ": " + current.getQuestionNumber() + " appears more than once"));
                }
            }
            for (int n = byNumber.firstKey() + 1; n < byNumber.lastKey(); n++) {
                if (!byNumber.containsKey(n)) {
                    errors.add(DetectedQcError.documentLevel(language, "GAP",
                            "Section " + label + ": question " + n + " is missing (numbers jump from "
                                    + byNumber.lowerKey(n) + " to " + byNumber.higherKey(n) + ")",
                            String.valueOf(n), null));
                }
            }
        }
        return errors;
    }

    /** Each section should start at {@code first}. */
    static List<DetectedQcError> startErrors(List<ExtractedQuestion> questions, String language, int first) {
        List<DetectedQcError> errors = new ArrayList<>();
        for (List<Numbered> section : bySection(questions).values()) {
            Numbered lowest = section.stream().min((a, b) -> Integer.compare(a.number(), b.number())).orElseThrow();
            if (lowest.number() != first) {
                errors.add(DetectedQcError.forQuestion(lowest.question().getQuestionNumber(), lowest.question().getId(),
                        language, "SEQUENCE", "Section " + label(section) + " starts with " + lowest.number()
                                + " — does not match the Parameter (" + first + ")",
                        String.valueOf(first), String.valueOf(lowest.number())));
            }
        }
        return errors;
    }
}
