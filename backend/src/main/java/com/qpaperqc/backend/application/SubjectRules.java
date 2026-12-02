package com.qpaperqc.backend.application;

/**
 * Rules tied to the manuscript's Subject. "Multiple" (a Subject Master entry, matched
 * case-insensitively) marks a paper spanning several subjects — often with alternative language
 * sections that reuse question numbers — so some features don't apply to it yet.
 */
public final class SubjectRules {

    public static final String MULTIPLE_SUBJECTS = "Multiple";

    private SubjectRules() {
    }

    public static boolean isMultiple(String subjectName) {
        return subjectName != null && MULTIPLE_SUBJECTS.equalsIgnoreCase(subjectName.trim());
    }
}
