package com.qpaperqc.backend.web.dto;

import java.time.OffsetDateTime;
import java.util.List;

/** {@code questionPositions} is only meaningful for logics that reorder questions within a page
 * (e.g. Logic 2/3) — empty for page-only logics. {@code optionPositions} (option letters, e.g.
 * "B","C") is only meaningful for logics that reorder options within a question (Logic 3) — empty
 * otherwise. {@code acceptedBy}/{@code acceptedAt} are null until Accept is clicked — this is how
 * the frontend restores Accept/Export button state across logout/login, not client-side state.
 * {@code optionsKeptInPlace}: questions whose options were not reordered because one of them is a
 * Pinned Option Master phrase — empty for logics that don't reorder options. {@code setLabels}: for
 * "As Per Excel" only, the sheet's set name (B, C, D…) of each copy in order; {@code skippedSets}: sets
 * in the sheet left out because they keep the original order (only filled when just generated). */
public record JumblingResponse(
        String transactionId,
        String logicType,
        List<Integer> positions,
        List<Integer> questionPositions,
        List<String> optionPositions,
        List<JumblingCopyResponse> copies,
        String acceptedBy,
        OffsetDateTime acceptedAt,
        List<String> optionsKeptInPlace,
        List<String> setLabels,
        List<String> skippedSets
) {
    public JumblingResponse(String transactionId, String logicType, List<Integer> positions, List<Integer> questionPositions,
                            List<String> optionPositions, List<JumblingCopyResponse> copies, String acceptedBy,
                            OffsetDateTime acceptedAt, List<String> optionsKeptInPlace) {
        this(transactionId, logicType, positions, questionPositions, optionPositions, copies, acceptedBy, acceptedAt,
                optionsKeptInPlace, List.of(), List.of());
    }

    public JumblingResponse(String transactionId, String logicType, List<Integer> positions, List<Integer> questionPositions,
                            List<String> optionPositions, List<JumblingCopyResponse> copies, String acceptedBy,
                            OffsetDateTime acceptedAt) {
        this(transactionId, logicType, positions, questionPositions, optionPositions, copies, acceptedBy, acceptedAt, List.of());
    }
}
