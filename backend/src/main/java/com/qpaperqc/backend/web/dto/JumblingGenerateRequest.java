package com.qpaperqc.backend.web.dto;

import java.util.List;

/** {@code questionPositions} is required only for logics that reorder questions within a page
 * (Logic 2/3); {@code optionPositions} (option letters, e.g. "B","C") is required only for logics
 * that also reorder options within a question (Logic 3). Both null/absent otherwise. */
public record JumblingGenerateRequest(
        String logicType,
        List<Integer> positions,
        List<Integer> questionPositions,
        List<String> optionPositions,
        int copyCount
) {
}
