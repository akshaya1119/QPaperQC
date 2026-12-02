package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ExtractedQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PinnedOptionMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.PinnedOptionMasterRepository;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Error Rule Master catalog entry "Pinned Option" (renamed from "Specific Option Only in Last
 * Option" — same rule, clearer name) — fully deterministic, no
 * LLM call needed: for each language present in the manuscript, checks every Pinned Option Master
 * phrase registered for THAT language (e.g. "All of the above") and flags any question where the
 * phrase appears as an option anywhere other than the end of the option list — several pinned
 * options may share the end together, in any order (see {@link #process}).
 *
 * <p>A bilingual paper checks each language against that language's own pinned entries — this
 * falls out naturally from grouping by language rather than needing special-casing, since a
 * monolingual paper is just the same code path with one group.
 *
 * <p>Matching is trim + case-insensitive exact match against the master's text (confirmed with
 * the user rather than fuzzy/substring matching — distinct wordings like "All of the above" and
 * "All the above" are registered as separate Pinned Option Master rows instead).
 */
@Component
public class PinnedOptionPositionProcessor implements QcRuleProcessor {

    private final PinnedOptionMasterRepository pinnedOptionMasterRepository;

    public PinnedOptionPositionProcessor(PinnedOptionMasterRepository pinnedOptionMasterRepository) {
        this.pinnedOptionMasterRepository = pinnedOptionMasterRepository;
    }

    @Override
    public String ruleName() {
        return "Pinned Option";
    }

    @Override
    public String explanation() {
        return """
                Checks that options such as "All of the above" or "None of these" — the phrases listed per language in Pinned Option Master — appear only at the end of a question's options. Several such options may share the end, in any order.
                Exact match against the Pinned Option Master list (no AI).""";
    }

    @Override
    public boolean requiresParameter() {
        return false;
    }

    @Override
    public List<DetectedQcError> process(List<ExtractedQuestion> questions, Integer parameter, QcProcessingContext context, boolean visualVerification) {
        List<DetectedQcError> errors = new ArrayList<>();

        List<PinnedOptionMaster> allPinnedOptions = pinnedOptionMasterRepository.findAll();
        if (allPinnedOptions.isEmpty()) {
            return errors;
        }

        for (Map.Entry<String, List<ExtractedQuestion>> entry : QcQuestionGrouping.groupByLanguage(questions).entrySet()) {
            String language = entry.getKey();
            List<ExtractedQuestion> group = entry.getValue();
            if (group.isEmpty()) {
                continue;
            }

            List<PinnedOptionMaster> pinnedForLanguage = allPinnedOptions.stream()
                    .filter(p -> language.equals(p.getLanguage()))
                    .toList();
            if (pinnedForLanguage.isEmpty()) {
                continue;
            }
            context.markLanguageChecked(language);

            context.progressStore().phase(context.runId(),
                    "Checking " + language + " (" + group.size() + " questions) for misplaced pinned options…");

            // Only "LAST" is implemented today — see PinnedOptionPosition's javadoc for how to
            // extend this when another position value is added.
            List<PinnedOptionMaster> lastPinned = pinnedForLanguage.stream()
                    .filter(p -> "LAST".equals(p.getPosition()))
                    .toList();
            if (lastPinned.isEmpty()) {
                continue;
            }

            for (ExtractedQuestion question : group) {
                List<String> options = question.getOptions();
                if (options.size() < 2) {
                    continue;
                }

                // Pinned options may share the tail in any order (e.g. C "Both (A) and (B)", D "None
                // of these") — "last" means "only other pinned options follow it", since two pinned
                // options can't both literally be the final one. So everything from the last
                // non-pinned option onwards is the allowed tail; a pinned option before that is
                // misplaced.
                int lastNonPinnedIndex = -1;
                for (int i = 0; i < options.size(); i++) {
                    if (matchingPinned(options.get(i), lastPinned) == null) {
                        lastNonPinnedIndex = i;
                    }
                }

                for (int i = 0; i < lastNonPinnedIndex; i++) {
                    PinnedOptionMaster pinned = matchingPinned(options.get(i), lastPinned);
                    if (pinned == null) {
                        continue;
                    }
                    String description = "Question " + question.getQuestionNumber() + " (" + language + "): '"
                            + pinned.getOptionText() + "' should only appear at the end of the options (followed by "
                            + "nothing but other pinned options) but was found as option "
                            + QcPromptFormatting.optionLabel(i) + ", before regular option "
                            + QcPromptFormatting.optionLabel(lastNonPinnedIndex) + ".";
                    errors.add(DetectedQcError.forQuestion(question.getQuestionNumber(), question.getId(), language,
                            "PINNED_OPTION_MISPLACED", description, "Last option", QcPromptFormatting.optionLabel(i)));
                }
            }
        }
        return errors;
    }

    private PinnedOptionMaster matchingPinned(String optionText, List<PinnedOptionMaster> pinnedOptions) {
        for (PinnedOptionMaster pinned : pinnedOptions) {
            if (matches(optionText, pinned.getOptionText())) {
                return pinned;
            }
        }
        return null;
    }

    private boolean matches(String optionText, String pinnedText) {
        if (optionText == null || pinnedText == null) {
            return false;
        }
        return optionText.trim().equalsIgnoreCase(pinnedText.trim());
    }
}
