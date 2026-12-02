package com.qpaperqc.backend.application.extraction;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Joins the results of consecutive extraction calls (chunks, or resplit halves) into one ordered
 * result while keeping passage / shared-figure groups intact across the cut between two calls.
 *
 * <p>Each call only sees its own pages, so a passage printed at the end of one call's pages can
 * have its questions in the next call. The extraction prompt asks Gemini to mark such questions
 * {@link #CONTINUED}; a question whose ref names no group in its own call is treated the same way.
 * Both are linked to the previous call's "open" group — the last group that no question in that
 * call referenced. Anything still unresolved stays {@link #CONTINUED} so an outer join can resolve
 * it; {@link #finish} clears whatever is left at the end, so a question never points at a group
 * that doesn't exist.
 *
 * <p>Refs must already be unique per call (see {@code QuestionExtractionService}), since Gemini
 * restarts its own numbering (G1, G2, …) on every call.
 */
final class QuestionGroupStitcher {

    static final String CONTINUED = "CONTINUED";

    private QuestionGroupStitcher() {
    }

    /** Rows and groups from one or more consecutive calls, in document order. */
    record Part(List<QuestionRow> rows, List<QuestionGroupRow> groups) {
    }

    static Part stitch(List<Part> parts) {
        List<QuestionRow> rows = new ArrayList<>();
        List<QuestionGroupRow> groups = new ArrayList<>();
        String openRef = null;

        for (Part part : parts) {
            Set<String> definedHere = new HashSet<>();
            part.groups().forEach(g -> definedHere.add(g.groupRef()));

            String lastResolvedRef = null;
            Set<String> referencedHere = new HashSet<>();
            for (QuestionRow row : part.rows()) {
                String ref = row.groupRef();
                if (ref != null && !definedHere.contains(ref)) {
                    ref = openRef != null ? openRef : CONTINUED;
                }
                rows.add(ref == null ? row : row.withGroupRef(ref));
                if (ref != null) {
                    referencedHere.add(ref);
                }
                lastResolvedRef = ref;
            }
            groups.addAll(part.groups());

            String openInPart = null;
            for (QuestionGroupRow group : part.groups()) {
                if (!referencedHere.contains(group.groupRef())) {
                    openInPart = group.groupRef();
                }
            }
            if (openInPart != null) {
                openRef = openInPart;
            } else if (part.rows().isEmpty()) {
                // A part with no questions (e.g. a blank page) leaves an open group open.
            } else if (lastResolvedRef == null || !lastResolvedRef.equals(openRef)) {
                // The group stays open only while questions are still running on into it.
                openRef = null;
            }
        }
        return new Part(rows, groups);
    }

    /** Final cleanup once every part is joined: drop refs that never resolved to a real group. */
    static Part finish(Part stitched) {
        Set<String> defined = new HashSet<>();
        stitched.groups().forEach(g -> defined.add(g.groupRef()));
        List<QuestionRow> rows = new ArrayList<>(stitched.rows().size());
        for (QuestionRow row : stitched.rows()) {
            rows.add(row.groupRef() != null && !defined.contains(row.groupRef()) ? row.withGroupRef(null) : row);
        }
        return new Part(rows, stitched.groups());
    }
}
