package com.qpaperqc.backend.application.extraction;

import java.util.List;

/** One Gemini call's outcome. {@code truncated} triggers recursive resplitting — see §7.
 * {@code groups} are the passage / shared-figure groups the call reported (refs local to this call). */
public record GeminiChunkResult(List<QuestionRow> rows, List<QuestionGroupRow> groups, boolean truncated) {
}
