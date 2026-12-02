package com.qpaperqc.backend.application.extraction;

/** One piece of a cell's text, alternating plain prose and delimited LaTeX math. */
public record LatexSegment(String text, boolean isMath) {
}
