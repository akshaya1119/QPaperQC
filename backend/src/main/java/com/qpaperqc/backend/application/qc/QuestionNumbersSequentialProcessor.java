package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Error Rule Master catalog entry "Sequential Question Numbers" (renamed from "Question Numbers
 * are Sequential" — same rule, reworded) — checked per language on a
 * bilingual paper, no parameter needed. Two independent checks: duplicate numbers (an error each,
 * with the surrounding context in the manuscript's own extraction order) and gaps in the sequence.
 */
@Component
public class QuestionNumbersSequentialProcessor implements QcRuleProcessor {

    @Override
    public String ruleName() {
        return "Sequential Question Numbers";
    }

    @Override
    public String explanation() {
        return """
                Checks each language's question numbers for repeats and gaps — e.g. 12, 13, 15 (14 missing), or 12 appearing twice.
                Exact check (no AI).""";
    }

    @Override
    public boolean requiresParameter() {
        return false;
    }

    @Override
    public List<DetectedQcError> process(List<ExtractedQuestion> questions, Integer parameter, QcProcessingContext context, boolean visualVerification) {
        List<DetectedQcError> errors = new ArrayList<>();

        // A sectioned paper numbers each section from the start again — check section by section.
        if (QcSectionNumbers.isSectioned(questions)) {
            for (Map.Entry<String, List<ExtractedQuestion>> entry : QcQuestionGrouping.groupByLanguage(questions).entrySet()) {
                context.markLanguageChecked(entry.getKey());
                errors.addAll(QcSectionNumbers.sequenceErrors(entry.getValue(), entry.getKey()));
            }
            return errors;
        }

        // The expected sequence spans the WHOLE paper, not just one language — on a bilingual
        // paper, a language that's missing an entire trailing/leading block of numbers (e.g.
        // Hindi never having any entry for 48-52 at all) would otherwise never even consider
        // those numbers part of its "range" to check, since its own extracted max stops short of
        // them. Only the other language sharing the same paper reveals the true expected range.
        List<Integer> allNumericValues = questions.stream()
                .map(ExtractedQuestion::getQuestionNumber)
                .filter(this::isNumeric)
                .map(value -> Integer.parseInt(value.trim()))
                .toList();
        Integer overallMin = allNumericValues.stream().min(Integer::compareTo).orElse(null);
        Integer overallMax = allNumericValues.stream().max(Integer::compareTo).orElse(null);

        for (Map.Entry<String, List<ExtractedQuestion>> entry : QcQuestionGrouping.groupByLanguage(questions).entrySet()) {
            String language = entry.getKey();
            List<ExtractedQuestion> sequenceOrdered = new ArrayList<>(entry.getValue());
            sequenceOrdered.sort(Comparator.comparingInt(ExtractedQuestion::getSequenceIndex));
            context.markLanguageChecked(language);

            List<String> nonNumeric = QcQuestionGrouping.findNonNumeric(sequenceOrdered);
            if (!nonNumeric.isEmpty()) {
                errors.add(DetectedQcError.documentLevel(language, "NON_NUMERIC",
                        "Following questions have non numeric numbers: " + String.join(", ", nonNumeric),
                        null, null));
                continue;
            }

            errors.addAll(findDuplicates(sequenceOrdered, language));
            if (overallMin != null && overallMax != null) {
                errors.addAll(findGaps(sequenceOrdered, language, overallMin, overallMax));
            }
        }
        return errors;
    }

    private boolean isNumeric(String value) {
        if (value == null) {
            return false;
        }
        try {
            Integer.parseInt(value.trim());
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private List<DetectedQcError> findDuplicates(List<ExtractedQuestion> sequenceOrdered, String language) {
        Map<Integer, List<ExtractedQuestion>> byValue = new LinkedHashMap<>();
        for (ExtractedQuestion q : sequenceOrdered) {
            int value = Integer.parseInt(q.getQuestionNumber().trim());
            byValue.computeIfAbsent(value, key -> new ArrayList<>()).add(q);
        }

        List<DetectedQcError> errors = new ArrayList<>();
        for (List<ExtractedQuestion> occurrences : byValue.values()) {
            if (occurrences.size() < 2) {
                continue;
            }
            // Each occurrence gets its own row, cross-referencing the next one in extraction order
            // (wrapping around) — every occurrence ends up flagged, not just the first repeat.
            for (int i = 0; i < occurrences.size(); i++) {
                ExtractedQuestion current = occurrences.get(i);
                ExtractedQuestion related = occurrences.get((i + 1) % occurrences.size());
                String description = "Duplicate Serial Numbers found: " + describe(sequenceOrdered, current)
                        + " and " + describe(sequenceOrdered, related);
                errors.add(DetectedQcError.duplicate(current.getQuestionNumber(), current.getId(), related.getId(),
                        language, description));
            }
        }
        return errors;
    }

    private String describe(List<ExtractedQuestion> sequenceOrdered, ExtractedQuestion question) {
        int index = sequenceOrdered.indexOf(question);
        return question.getQuestionNumber() + " (between " + neighbor(sequenceOrdered, index, -1)
                + " and " + neighbor(sequenceOrdered, index, 1) + ")";
    }

    private String neighbor(List<ExtractedQuestion> sequenceOrdered, int index, int offset) {
        int neighborIndex = index + offset;
        if (neighborIndex < 0 || neighborIndex >= sequenceOrdered.size()) {
            return "none";
        }
        return sequenceOrdered.get(neighborIndex).getQuestionNumber();
    }

    /** {@code min}/{@code max} are the whole paper's expected range (see {@link #process}), not
     * this language's own — a language missing an entire block of numbers still gets checked
     * against every number the paper as a whole is expected to have. */
    private List<DetectedQcError> findGaps(List<ExtractedQuestion> sequenceOrdered, String language, int min, int max) {
        TreeSet<Integer> values = new TreeSet<>();
        for (ExtractedQuestion q : sequenceOrdered) {
            values.add(Integer.parseInt(q.getQuestionNumber().trim()));
        }

        List<Integer> missing = new ArrayList<>();
        for (int v = min; v <= max; v++) {
            if (!values.contains(v)) {
                missing.add(v);
            }
        }
        if (missing.isEmpty()) {
            return List.of();
        }

        String missingList = summarizeRanges(missing);
        String description = "Question numbers are not sequential in " + language
                + " — Serial Numbers " + missingList + " are missing";
        return List.of(DetectedQcError.documentLevel(language, "SEQUENCE_GAP", description, null, missingList));
    }

    /** Collapses consecutive runs into "a-b" ranges (e.g. [38,39,40,48,49] -&gt; "38-40, 48-49") —
     * far more readable than a flat comma list once a gap spans more than a couple of numbers. */
    private String summarizeRanges(List<Integer> sortedMissing) {
        List<String> parts = new ArrayList<>();
        int i = 0;
        while (i < sortedMissing.size()) {
            int start = sortedMissing.get(i);
            int end = start;
            while (i + 1 < sortedMissing.size() && sortedMissing.get(i + 1) == end + 1) {
                end = sortedMissing.get(++i);
            }
            parts.add(start == end ? String.valueOf(start) : start + "-" + end);
            i++;
        }
        return String.join(", ", parts);
    }
}
