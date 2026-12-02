package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.application.PaperType;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PaperConfigMaster;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Error Rule Master catalog entry "Paper Type" — fully deterministic, no LLM call needed: checks
 * that the set of languages actually extracted from the manuscript agrees with what the run's
 * selected Paper Config declares, on two independent fronts:
 *
 * <ol>
 *   <li>The <em>count</em> of distinct languages extracted must match what {@code paperType}
 *   implies — one for {@link PaperType#SINGLE}, two for {@link PaperType#BILINGUAL}, and for
 *   {@link PaperType#MIXED} however many Field1 lists (at least two).</li>
 *   <li>The <em>names</em> of those languages must match Field1 — a comma-separated list of the
 *   expected language name(s) (e.g. {@code "ENGLISH"} or {@code "ENGLISH,HINDI"}), matched
 *   trim + case-insensitive, the same convention {@link PinnedOptionPositionProcessor} uses for
 *   matching pinned option text.</li>
 * </ol>
 *
 * <p>If Field1 itself doesn't have the right number of entries for the declared paper type, that's
 * a misconfigured Paper Config rather than a manuscript defect — reported as its own error category
 * and the name-match check is skipped, since it can't be meaningfully evaluated.
 */
@Component
public class PaperTypeProcessor implements QcRuleProcessor {

    @Override
    public String ruleName() {
        return "Paper Type";
    }

    @Override
    public String explanation() {
        return """
                Checks that the languages found in the paper match the selected Paper Config: Single = 1 language, Bilingual = 2, Mixed = the languages listed in Field1 — and that their names match Field1, with none missing and none extra.
                Needs: a Paper Config with Field1 filled in. Exact check (no AI).""";
    }

    @Override
    public boolean requiresParameter() {
        return false;
    }

    @Override
    public List<DetectedQcError> process(List<ExtractedQuestion> questions, Integer parameter,
                                          QcProcessingContext context, boolean visualVerification) {
        List<DetectedQcError> errors = new ArrayList<>();

        PaperConfigMaster paperConfig = context.paperConfig();
        if (paperConfig == null) {
            errors.add(DetectedQcError.documentLevel(null, "PAPER_CONFIG_MISSING",
                    "Paper Config not selected for this run — cannot determine the expected paper type.",
                    null, null));
            return errors;
        }

        PaperType paperType;
        try {
            paperType = PaperType.valueOf(paperConfig.getPaperType());
        } catch (IllegalArgumentException e) {
            errors.add(DetectedQcError.documentLevel(null, "PAPER_CONFIG_FIELD1_INVALID",
                    "Paper Config's Paper Type (\"" + paperConfig.getPaperType() + "\") is not a recognized value.",
                    null, paperConfig.getPaperType()));
            return errors;
        }
        List<String> expectedLanguages = parseField1(paperConfig.getField1());
        if (paperType == PaperType.MIXED && expectedLanguages.size() < 2) {
            errors.add(DetectedQcError.documentLevel(null, "PAPER_CONFIG_FIELD1_INVALID",
                    "Paper Config's Field1 (\"" + nullToEmpty(paperConfig.getField1()) + "\") must list every language "
                            + "of a MIXED paper — at least two, e.g. \"Hindi, English, Sanskrit, Urdu\".",
                    "2+", String.valueOf(expectedLanguages.size())));
            return errors;
        }
        int expectedLanguageCount = switch (paperType) {
            case SINGLE -> 1;
            case BILINGUAL -> 2;
            case MIXED -> expectedLanguages.size();
        };

        Set<String> extractedLanguages = new LinkedHashSet<>();
        for (var entry : QcQuestionGrouping.groupByLanguage(questions).entrySet()) {
            if (!entry.getValue().isEmpty()) {
                extractedLanguages.add(entry.getKey());
                context.markLanguageChecked(entry.getKey());
            }
        }

        if (extractedLanguages.size() != expectedLanguageCount) {
            String description = "Manuscript's Paper Type is " + paperType + ", which expects "
                    + expectedLanguageCount + " language(s), but " + extractedLanguages.size()
                    + " were extracted: " + String.join(", ", extractedLanguages);
            errors.add(DetectedQcError.documentLevel(null, "PAPER_TYPE_LANG_COUNT", description,
                    String.valueOf(expectedLanguageCount), String.valueOf(extractedLanguages.size())));
        }

        if (expectedLanguages.size() != expectedLanguageCount) {
            String description = "Paper Config's Field1 (\"" + nullToEmpty(paperConfig.getField1())
                    + "\") must list exactly " + expectedLanguageCount + " language(s) for a " + paperType
                    + " paper, but has " + expectedLanguages.size() + ".";
            errors.add(DetectedQcError.documentLevel(null, "PAPER_CONFIG_FIELD1_INVALID", description,
                    String.valueOf(expectedLanguageCount), String.valueOf(expectedLanguages.size())));
            return errors;
        }

        for (String expected : expectedLanguages) {
            boolean found = extractedLanguages.stream().anyMatch(actual -> actual.equalsIgnoreCase(expected));
            if (!found) {
                String description = "Paper Config's Field1 expects \"" + expected
                        + "\" but no questions were extracted under that language.";
                errors.add(DetectedQcError.documentLevel(expected, "PAPER_TYPE_LANGUAGE_MISMATCH", description,
                        expected, String.join(", ", extractedLanguages)));
            }
        }
        for (String actual : extractedLanguages) {
            boolean expected = expectedLanguages.stream().anyMatch(actual::equalsIgnoreCase);
            if (!expected) {
                String description = "Questions were extracted under \"" + actual
                        + "\" but that language is not listed in the Paper Config's Field1.";
                errors.add(DetectedQcError.documentLevel(actual, "PAPER_TYPE_LANGUAGE_MISMATCH", description,
                        String.join(", ", expectedLanguages), actual));
            }
        }

        return errors;
    }

    private List<String> parseField1(String field1) {
        List<String> result = new ArrayList<>();
        if (field1 == null) {
            return result;
        }
        for (String part : field1.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                result.add(trimmed);
            }
        }
        return result;
    }

    private String nullToEmpty(String value) {
        return value == null ? "" : value;
    }
}
