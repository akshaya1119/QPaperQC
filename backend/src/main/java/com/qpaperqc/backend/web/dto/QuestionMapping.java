package com.qpaperqc.backend.web.dto;

import java.util.List;

/** {@code options} carries this question's option slots, in the copy's own slot order: for slot
 * {@code i}, {@code optionNumberInCopy} is that question's standard {@code i}-th label (e.g. "A" is
 * always slot 1 — options keep their fixed slot names, unlike questions which get renumbered) and
 * {@code optionInMaster} is the *original* option letter now sitting in that slot. For logics that
 * don't reorder options (Logic 1/2), the two are always equal — same behavior as before this shape
 * existed, just expressed richer for Logic 3 (option reorder), where they genuinely differ.
 * {@code pageNumberInMaster}/{@code pageNumberInCopy} are 1-indexed content-page numbers — which
 * page this question originally sat on, and which page slot it landed in in this copy. */
public record QuestionMapping(
        String originalQuestionNumber,
        String newQuestionNumber,
        List<OptionMapping> options,
        int pageNumberInMaster,
        int pageNumberInCopy
) {
    public record OptionMapping(String optionNumberInCopy, String optionInMaster) {
    }
}
