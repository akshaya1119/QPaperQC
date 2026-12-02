package com.qpaperqc.backend.web.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.UUID;

/** {@code paperConfigId} is nullable at this layer — the Error Processing screen requires a
 * selection before it lets an operator submit, but the backend stays lenient (no @NotNull) so an
 * older client or a script can still start a run without one. */
public record QcRunRequest(
        UUID paperConfigId,
        @NotEmpty @Valid List<RuleSelection> rules
) {
    /** {@code parameter} is optional — {@code null} if the operator left it blank; each rule's own
     * processor decides whether that's acceptable (question-extractor.md's Error Rule Master plan).
     * {@code visual} opts into attaching the manuscript's source PDF for rules that support it
     * (currently just Duplicate question) — false/default is the cheaper text-only check. */
    public record RuleSelection(
            @NotNull UUID ruleId,
            Integer parameter,
            boolean visual
    ) {
    }
}
