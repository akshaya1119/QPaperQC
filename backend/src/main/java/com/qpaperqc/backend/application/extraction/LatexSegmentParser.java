package com.qpaperqc.backend.application.extraction;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Splits a cell's string value into alternating plain-text and math segments — excel-generator.md §3.2 step 1. */
public final class LatexSegmentParser {

    // Alternative 1 matches $...$; alternative 2 matches \(...\) (a literal backslash-paren
    // delimiter, built via Pattern.quote to avoid hand-escaping regex-inside-Java-string errors).
    private static final Pattern MATH_PATTERN = Pattern.compile(
            "\\$(.+?)\\$|" + Pattern.quote("\\(") + "(.+?)" + Pattern.quote("\\)"),
            Pattern.DOTALL);

    private LatexSegmentParser() {
    }

    public static List<LatexSegment> parse(String value) {
        List<LatexSegment> segments = new ArrayList<>();
        if (value == null || value.isEmpty()) {
            return segments;
        }

        Matcher matcher = MATH_PATTERN.matcher(value);
        int lastEnd = 0;
        while (matcher.find()) {
            if (matcher.start() > lastEnd) {
                segments.add(new LatexSegment(value.substring(lastEnd, matcher.start()), false));
            }
            String inner = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
            segments.add(new LatexSegment(inner, true));
            lastEnd = matcher.end();
        }
        if (lastEnd < value.length()) {
            segments.add(new LatexSegment(value.substring(lastEnd), false));
        }
        return segments;
    }

    public static boolean hasMathSegment(List<LatexSegment> segments) {
        return segments.stream().anyMatch(LatexSegment::isMath);
    }

    /** Strips delimiters but keeps inner content — the plain-text fallback per §3.2 step 5. */
    public static String stripDelimiters(List<LatexSegment> segments) {
        StringBuilder sb = new StringBuilder();
        for (LatexSegment segment : segments) {
            sb.append(segment.text());
        }
        return sb.toString();
    }
}
