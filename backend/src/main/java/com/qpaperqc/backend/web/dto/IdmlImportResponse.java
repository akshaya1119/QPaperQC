package com.qpaperqc.backend.web.dto;

import java.util.List;

/** Shared shape for both preview (nothing persisted) and confirm (persisted) responses.
 * {@code questionsPerPage}: questions on each content page as the file now stands, page 1 first;
 * {@code roughWorkPages}: pages after the content pages that aren't back covers. */
public record IdmlImportResponse(
        int actualPageCount,
        List<IdmlImportQuestionPreview> questions,
        List<Integer> questionsPerPage,
        int roughWorkPages
) {
}
