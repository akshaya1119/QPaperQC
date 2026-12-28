package com.qpaperqc.backend.application.idml;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves and automatically adapts catch/manuscript-specific variables when a saved cover page
 * design (from a reusable template, another catch/manuscript, or an imported PDF/IDML) is loaded
 * into a target catch.
 *
 * <p>Handles both explicit {@code {{VARIABLE}}} tokens and concrete value substitution from a
 * source catch (paper/catch code, subject, program, group, session, duration, question count).
 * Per-copy jumbling tokens ({@code {{SERIES}}}, {@code {{HEADER}}}, {@code {{FOOTER}}},
 * {@code {{BOOKLET_NO}}}) are intentionally left untouched so {@link CoverPageDesign#forSeries}
 * resolves them during export.
 */
public final class CoverPageVariableResolver {

    private CoverPageVariableResolver() {
    }

    /** Metadata for a single catch (manuscript transaction) used for variable replacement. */
    public record CatchVariables(
            String transactionId,
            String code,
            String manuscriptName,
            String groupName,
            String programCode,
            String programName,
            String subjectName,
            String examTypeName,
            String sessionName,
            Integer durationMinutes,
            Integer questionCount,
            String language
    ) {
        public String paperCode() {
            if (notBlank(code)) return code.trim();
            return notBlank(transactionId) ? transactionId.trim() : "";
        }

        public String subjectDisplay() {
            if (notBlank(subjectName)) return subjectName.trim();
            if (notBlank(manuscriptName)) return stripExtension(manuscriptName.trim());
            return "";
        }

        public String subjectSubtitleDefault() {
            String s = subjectDisplay();
            return s.isEmpty() ? "" : "(" + s + ")";
        }

        public String examTitleDefault() {
            if (notBlank(programName) && notBlank(examTypeName)) {
                return programName.trim() + " " + examTypeName.trim();
            }
            if (notBlank(programName)) return programName.trim();
            if (notBlank(examTypeName)) return examTypeName.trim();
            return "";
        }

        public String formattedTimeEn() {
            if (durationMinutes == null || durationMinutes <= 0) return "";
            return "Time : " + formatDurationEn(durationMinutes);
        }

        public String formattedTimeHi() {
            if (durationMinutes == null || durationMinutes <= 0) return "";
            return "समय : " + formatDurationHi(durationMinutes);
        }

        public Map<String, String> asTokenMap() {
            Map<String, String> map = new LinkedHashMap<>();
            map.put("PAPER_CODE", paperCode());
            map.put("CATCH_NO", paperCode());
            map.put("CATCH_CODE", paperCode());
            map.put("CODE", paperCode());
            map.put("TRANSACTION_ID", nz(transactionId));
            map.put("MANUSCRIPT_NAME", notBlank(manuscriptName) ? stripExtension(manuscriptName) : "");
            map.put("SUBJECT", subjectDisplay());
            map.put("SUBJECT_NAME", subjectDisplay());
            map.put("PROGRAM", nz(programName));
            map.put("PROGRAM_NAME", nz(programName));
            map.put("PROGRAM_CODE", nz(programCode));
            map.put("GROUP", nz(groupName));
            map.put("GROUP_NAME", nz(groupName));
            map.put("EXAM_TYPE", nz(examTypeName));
            map.put("SESSION", nz(sessionName));
            map.put("SESSION_NAME", nz(sessionName));
            map.put("DURATION", durationMinutes != null && durationMinutes > 0 ? formatDurationEn(durationMinutes) : "");
            map.put("TIME_EN", formattedTimeEn());
            map.put("TIME_HI", formattedTimeHi());
            map.put("TOTAL_QUESTIONS", questionCount != null && questionCount > 0 ? String.valueOf(questionCount) : "");
            map.put("QUESTION_COUNT", questionCount != null && questionCount > 0 ? String.valueOf(questionCount) : "");
            return map;
        }
    }

    public record VariableChange(String field, String oldValue, String newValue) {
    }

    public record AdaptResult(CoverPageDesign design, List<VariableChange> changes) {
    }

    /**
     * Adapts {@code rawDesign} for {@code target}. If {@code source} is provided (e.g. importing a
     * design saved on another catch), concrete values from {@code source} are swapped with the
     * corresponding values from {@code target} in addition to replacing {@code {{...}}} tokens.
     */
    public static AdaptResult adaptForCatch(CoverPageDesign rawDesign, CatchVariables source, CatchVariables target) {
        CoverPageDesign d = (rawDesign == null ? CoverPageDesign.defaultBooklet(null, null, null) : rawDesign).normalized();
        if (target == null) {
            return new AdaptResult(d, List.of());
        }

        List<VariableChange> changes = new ArrayList<>();
        Map<String, String> tokens = target.asTokenMap();

        // 1. Paper code: update directly to target catch code when available (and track change)
        String paperCode = d.paperCode();
        String targetCode = target.paperCode();
        if (notBlank(targetCode) && !Objects.equals(paperCode, targetCode)) {
            String next = targetCode;
            changes.add(new VariableChange("Paper Code", paperCode, next));
            paperCode = next;
        } else {
            paperCode = applyText(paperCode, source, target, tokens);
        }

        // 2. Exam title
        String examTitle = applyText(d.examTitle(), source, target, tokens);
        if (source != null && notBlank(target.examTitleDefault())
                && eqIgnoreCase(d.examTitle(), source.examTitleDefault())) {
            examTitle = target.examTitleDefault();
        }
        recordIfChanged(changes, "Exam Title", d.examTitle(), examTitle);

        // 3. Course title & subject subtitle
        String courseTitle = applyText(d.courseTitle(), source, target, tokens);
        recordIfChanged(changes, "Course Title", d.courseTitle(), courseTitle);

        String subjectSubtitle = applyText(d.subjectSubtitle(), source, target, tokens);
        String targetSubject = target.subjectDisplay();
        if (notBlank(targetSubject)) {
            boolean matchesSourceSubject = source != null && (
                    containsIgnoreCase(d.subjectSubtitle(), source.subjectDisplay())
                            || eqIgnoreCase(unwrapParens(d.subjectSubtitle()), source.subjectDisplay())
            );
            boolean hadToken = containsSubjectToken(d.subjectSubtitle());
            boolean isPlaceholderDefault = "(First Aid and Health)".equalsIgnoreCase(d.subjectSubtitle().trim())
                    && !"First Aid and Health".equalsIgnoreCase(targetSubject);
            if ((matchesSourceSubject && Objects.equals(subjectSubtitle, d.subjectSubtitle()))
                    || isPlaceholderDefault) {
                subjectSubtitle = wrapLike(d.subjectSubtitle(), targetSubject);
            } else if (!hadToken && source == null && !containsIgnoreCase(d.subjectSubtitle(), targetSubject)
                    && d.subjectSubtitle().isBlank()) {
                subjectSubtitle = "(" + targetSubject + ")";
            }
        }
        recordIfChanged(changes, "Subject", d.subjectSubtitle(), subjectSubtitle);

        // 4. Time (EN / HI) when duration changes between source and target catches
        String timeEn = applyText(d.timeEn(), source, target, tokens);
        String timeHi = applyText(d.timeHi(), source, target, tokens);
        if (target.durationMinutes() != null && target.durationMinutes() > 0) {
            boolean durationDiffers = source != null
                    && source.durationMinutes() != null
                    && !source.durationMinutes().equals(target.durationMinutes());
            if (durationDiffers || (source != null && eqIgnoreCase(d.timeEn(), source.formattedTimeEn()))) {
                timeEn = target.formattedTimeEn();
                if (d.bilingual() && notBlank(target.formattedTimeHi())) {
                    timeHi = target.formattedTimeHi();
                }
            }
        }
        recordIfChanged(changes, "Time (EN)", d.timeEn(), timeEn);
        recordIfChanged(changes, "Time (HI)", d.timeHi(), timeHi);

        // 5. All other text fields, instructions, custom blocks, and per-series overrides
        String bookletLabel = applyText(d.bookletNumberLabel(), source, target, tokens);
        String bookletNo = applyText(d.bookletNumber(), source, target, tokens);
        String seriesLabel = applyText(d.seriesLabel(), source, target, tokens);
        String maxMarksEn = applyText(d.maxMarksEn(), source, target, tokens);
        String maxMarksHi = applyText(d.maxMarksHi(), source, target, tokens);
        String invigEn = applyText(d.invigilatorLabelEn(), source, target, tokens);
        String invigHi = applyText(d.invigilatorLabelHi(), source, target, tokens);
        String candHeadEn = applyText(d.candidateHeadingEn(), source, target, tokens);
        String candHeadHi = applyText(d.candidateHeadingHi(), source, target, tokens);
        String frontTitleEn = applyText(d.frontInstructionsTitleEn(), source, target, tokens);
        String frontTitleHi = applyText(d.frontInstructionsTitleHi(), source, target, tokens);
        String frontFooterEn = applyText(d.frontFooterNoteEn(), source, target, tokens);
        String frontFooterHi = applyText(d.frontFooterNoteHi(), source, target, tokens);
        String backTitleEn = applyText(d.backInstructionsTitleEn(), source, target, tokens);
        String backTitleHi = applyText(d.backInstructionsTitleHi(), source, target, tokens);
        String omrTitleEn = applyText(d.omrExampleTitleEn(), source, target, tokens);
        String omrTitleHi = applyText(d.omrExampleTitleHi(), source, target, tokens);
        String omrNoteEn = applyText(d.omrExampleNoteEn(), source, target, tokens);
        String omrNoteHi = applyText(d.omrExampleNoteHi(), source, target, tokens);

        List<CoverPageDesign.InstructionItem> frontInst = adaptInstructions(d.frontInstructions(), source, target, tokens);
        List<CoverPageDesign.InstructionItem> backBefore = adaptInstructions(d.backInstructionsBeforeExample(), source, target, tokens);
        List<CoverPageDesign.InstructionItem> backAfter = adaptInstructions(d.backInstructionsAfterExample(), source, target, tokens);
        List<CoverPageDesign.CustomTextBlock> frontBlocks = adaptBlocks(d.frontCustomBlocks(), source, target, tokens);
        List<CoverPageDesign.CustomTextBlock> backBlocks = adaptBlocks(d.backCustomBlocks(), source, target, tokens);

        if (!Objects.equals(d.frontInstructions(), frontInst)) {
            changes.add(new VariableChange("Front Instructions", "Source values/tokens", "Updated for " + targetCode));
        }
        if (!Objects.equals(d.backInstructionsBeforeExample(), backBefore)
                || !Objects.equals(d.backInstructionsAfterExample(), backAfter)) {
            changes.add(new VariableChange("Back Instructions", "Source values/tokens", "Updated for " + targetCode));
        }
        if (!Objects.equals(d.frontCustomBlocks(), frontBlocks)
                || !Objects.equals(d.backCustomBlocks(), backBlocks)) {
            changes.add(new VariableChange("Custom Text Blocks", "Source values/tokens", "Updated for " + targetCode));
        }

        Map<String, CoverPageDesign.SeriesOverrides> adaptedOverrides = new LinkedHashMap<>();
        d.seriesOverrides().forEach((k, ov) -> adaptedOverrides.put(k, new CoverPageDesign.SeriesOverrides(
                ov.bookletNumber() == null ? null : applyText(ov.bookletNumber(), source, target, tokens),
                ov.frontInstructions() == null ? null : adaptInstructions(ov.frontInstructions(), source, target, tokens),
                ov.frontFooterNoteEn() == null ? null : applyText(ov.frontFooterNoteEn(), source, target, tokens),
                ov.frontFooterNoteHi() == null ? null : applyText(ov.frontFooterNoteHi(), source, target, tokens),
                ov.backInstructionsBeforeExample() == null ? null : adaptInstructions(ov.backInstructionsBeforeExample(), source, target, tokens),
                ov.backInstructionsAfterExample() == null ? null : adaptInstructions(ov.backInstructionsAfterExample(), source, target, tokens)
        )));

        CoverPageDesign adapted = new CoverPageDesign(
                d.bilingual(),
                d.showQrCode(),
                paperCode,
                bookletLabel,
                bookletNo,
                d.showWatermark(),
                examTitle,
                courseTitle,
                subjectSubtitle,
                seriesLabel,
                d.series(),
                d.availableSeries(),
                timeEn,
                timeHi,
                maxMarksEn,
                maxMarksHi,
                invigEn,
                invigHi,
                candHeadEn,
                candHeadHi,
                d.candidateFields(),
                frontTitleEn,
                frontTitleHi,
                frontInst,
                frontFooterEn,
                frontFooterHi,
                frontBlocks,
                d.backShowQrCode(),
                backTitleEn,
                backTitleHi,
                backBefore,
                d.showOmrExample(),
                omrTitleEn,
                omrTitleHi,
                omrNoteEn,
                omrNoteHi,
                backAfter,
                backBlocks,
                adaptedOverrides
        ).normalized();

        return new AdaptResult(adapted, changes);
    }

    private static List<CoverPageDesign.InstructionItem> adaptInstructions(
            List<CoverPageDesign.InstructionItem> items,
            CatchVariables source,
            CatchVariables target,
            Map<String, String> tokens
    ) {
        return items.stream()
                .map(item -> new CoverPageDesign.InstructionItem(
                        item.number(),
                        applyText(item.en(), source, target, tokens),
                        applyText(item.hi(), source, target, tokens)
                ))
                .toList();
    }

    private static List<CoverPageDesign.CustomTextBlock> adaptBlocks(
            List<CoverPageDesign.CustomTextBlock> blocks,
            CatchVariables source,
            CatchVariables target,
            Map<String, String> tokens
    ) {
        return blocks.stream()
                .map(b -> new CoverPageDesign.CustomTextBlock(
                        b.id(),
                        b.label(),
                        applyText(b.text(), source, target, tokens),
                        b.align(),
                        b.fontSize(),
                        b.bold()
                ))
                .toList();
    }

    private static String applyText(String text, CatchVariables source, CatchVariables target, Map<String, String> tokens) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String out = text;

        // 1. Replace explicit {{TOKEN}} and {TOKEN} placeholders for catch-level variables.
        // Note: SERIES, HEADER, FOOTER, BOOKLET_NO are NOT in tokens so they remain for export-time substitution.
        for (Map.Entry<String, String> entry : tokens.entrySet()) {
            String key = entry.getKey();
            String val = entry.getValue();
            if (val != null && !val.isEmpty()) {
                out = out.replace("{{" + key + "}}", val).replace("{" + key + "}", val);
            }
        }

        // 2. Concrete value replacement when importing from a known source catch
        if (source != null) {
            out = replaceExactToken(out, source.paperCode(), target.paperCode(), true);
            out = replaceExactPhrase(out, source.subjectDisplay(), target.subjectDisplay());
            out = replaceExactPhrase(out, source.programName(), target.programName());
            out = replaceExactPhrase(out, source.groupName(), target.groupName());
            out = replaceExactPhrase(out, source.sessionName(), target.sessionName());
            out = replaceExactPhrase(out, source.examTypeName(), target.examTypeName());
        }

        // 3. Question count phrase update in instructions if target count is known and differs from source count
        if (target.questionCount() != null && target.questionCount() > 0) {
            String targetCount = String.valueOf(target.questionCount());
            if (source != null && source.questionCount() != null && source.questionCount() > 0
                    && !source.questionCount().equals(target.questionCount())) {
                String srcCount = Pattern.quote(String.valueOf(source.questionCount()));
                out = Pattern.compile("(?i)\\b(contains|all|total(?:\\s+of)?)\\s+" + srcCount + "(\\s+questions?)\\b")
                        .matcher(out).replaceAll("$1 " + targetCount + "$2");
                out = Pattern.compile("(सभी|कुल|में)\\s*" + srcCount + "(\\s*प्रश्नों?)")
                        .matcher(out).replaceAll("$1 " + targetCount + "$2");
            }
        }

        return out;
    }

    private static String replaceExactToken(String text, String sourceVal, String targetVal, boolean wordBoundary) {
        if (!notBlank(sourceVal) || !notBlank(targetVal) || sourceVal.trim().equals(targetVal.trim())) {
            return text;
        }
        String src = sourceVal.trim();
        if (src.length() < 3) {
            return text;
        }
        String regex = wordBoundary
                ? "(?<![A-Za-z0-9])" + Pattern.quote(src) + "(?![A-Za-z0-9])"
                : Pattern.quote(src);
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE)
                .matcher(text).replaceAll(Matcher.quoteReplacement(targetVal.trim()));
    }

    private static String replaceExactPhrase(String text, String sourceVal, String targetVal) {
        if (!notBlank(sourceVal) || !notBlank(targetVal) || eqIgnoreCase(sourceVal, targetVal)) {
            return text;
        }
        String src = sourceVal.trim();
        if (src.length() < 3) {
            return text;
        }
        return Pattern.compile(Pattern.quote(src), Pattern.CASE_INSENSITIVE)
                .matcher(text).replaceAll(Matcher.quoteReplacement(targetVal.trim()));
    }

    private static String wrapLike(String original, String value) {
        String trimmed = original == null ? "" : original.trim();
        if (trimmed.startsWith("(") && trimmed.endsWith(")")) {
            return "(" + value + ")";
        }
        return value;
    }

    private static String unwrapParens(String s) {
        if (s == null) return "";
        String t = s.trim();
        if (t.startsWith("(") && t.endsWith(")") && t.length() >= 2) {
            return t.substring(1, t.length() - 1).trim();
        }
        return t;
    }

    private static boolean containsSubjectToken(String s) {
        return s != null && (s.contains("{{SUBJECT}}") || s.contains("{SUBJECT}")
                || s.contains("{{SUBJECT_NAME}}") || s.contains("{SUBJECT_NAME}"));
    }

    private static void recordIfChanged(List<VariableChange> changes, String field, String oldVal, String newVal) {
        if (!Objects.equals(nz(oldVal), nz(newVal))) {
            changes.add(new VariableChange(field, nz(oldVal), nz(newVal)));
        }
    }

    public static String formatDurationEn(int minutes) {
        if (minutes % 60 == 0) {
            int h = minutes / 60;
            return h == 1 ? "1 Hour" : h + " Hours";
        }
        if (minutes > 60) {
            int h = minutes / 60;
            int m = minutes % 60;
            return h + (h == 1 ? " Hour " : " Hours ") + m + " Minutes";
        }
        return minutes + " Minutes";
    }

    public static String formatDurationHi(int minutes) {
        if (minutes % 60 == 0) {
            int h = minutes / 60;
            return h + " घण्टे";
        }
        if (minutes > 60) {
            int h = minutes / 60;
            int m = minutes % 60;
            return h + " घण्टे " + m + " मिनट";
        }
        return minutes + " मिनट";
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    private static boolean containsIgnoreCase(String haystack, String needle) {
        if (!notBlank(haystack) || !notBlank(needle)) return false;
        return haystack.toLowerCase().contains(needle.trim().toLowerCase());
    }

    private static boolean eqIgnoreCase(String a, String b) {
        return notBlank(a) && notBlank(b) && a.trim().equalsIgnoreCase(b.trim());
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
