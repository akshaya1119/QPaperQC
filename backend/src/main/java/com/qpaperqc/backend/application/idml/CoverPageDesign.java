package com.qpaperqc.backend.application.idml;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Structured front and back booklet cover page design matching a standard exam booklet spread
 * (paper code, booklet number, QR placeholder, Series A/B/C/D header badge, candidate fill-in
 * fields, time/marks/invigilator signature, bilingual instructions, OMR bubble example, custom
 * text blocks, and optional independent multi-page lists {@code frontPages} / {@code backPages}).
 */
public record CoverPageDesign(
        boolean bilingual,
        boolean showQrCode,
        String paperCode,
        String bookletNumberLabel,
        String bookletNumber,
        boolean showWatermark,
        String examTitle,
        String courseTitle,
        String subjectSubtitle,
        String seriesLabel,
        String series,
        List<String> availableSeries,
        String timeEn,
        String timeHi,
        String maxMarksEn,
        String maxMarksHi,
        String invigilatorLabelEn,
        String invigilatorLabelHi,
        String candidateHeadingEn,
        String candidateHeadingHi,
        List<CandidateFieldItem> candidateFields,
        String frontInstructionsTitleEn,
        String frontInstructionsTitleHi,
        List<InstructionItem> frontInstructions,
        String frontFooterNoteEn,
        String frontFooterNoteHi,
        List<CustomTextBlock> frontCustomBlocks,
        boolean backShowQrCode,
        String backInstructionsTitleEn,
        String backInstructionsTitleHi,
        List<InstructionItem> backInstructionsBeforeExample,
        boolean showOmrExample,
        String omrExampleTitleEn,
        String omrExampleTitleHi,
        String omrExampleNoteEn,
        String omrExampleNoteHi,
        List<InstructionItem> backInstructionsAfterExample,
        List<CustomTextBlock> backCustomBlocks,
        Map<String, SeriesOverrides> seriesOverrides,
        Integer frontCoverPageCount,
        Integer backCoverPageCount,
        List<CoverPageItem> frontPages,
        List<CoverPageItem> backPages
) {

    /** Backward-compatible 39-arg constructor used by importers/adapters/tests predating multi-page covers. */
    public CoverPageDesign(
            boolean bilingual,
            boolean showQrCode,
            String paperCode,
            String bookletNumberLabel,
            String bookletNumber,
            boolean showWatermark,
            String examTitle,
            String courseTitle,
            String subjectSubtitle,
            String seriesLabel,
            String series,
            List<String> availableSeries,
            String timeEn,
            String timeHi,
            String maxMarksEn,
            String maxMarksHi,
            String invigilatorLabelEn,
            String invigilatorLabelHi,
            String candidateHeadingEn,
            String candidateHeadingHi,
            List<CandidateFieldItem> candidateFields,
            String frontInstructionsTitleEn,
            String frontInstructionsTitleHi,
            List<InstructionItem> frontInstructions,
            String frontFooterNoteEn,
            String frontFooterNoteHi,
            List<CustomTextBlock> frontCustomBlocks,
            boolean backShowQrCode,
            String backInstructionsTitleEn,
            String backInstructionsTitleHi,
            List<InstructionItem> backInstructionsBeforeExample,
            boolean showOmrExample,
            String omrExampleTitleEn,
            String omrExampleTitleHi,
            String omrExampleNoteEn,
            String omrExampleNoteHi,
            List<InstructionItem> backInstructionsAfterExample,
            List<CustomTextBlock> backCustomBlocks,
            Map<String, SeriesOverrides> seriesOverrides
    ) {
        this(
                bilingual, showQrCode, paperCode, bookletNumberLabel, bookletNumber, showWatermark,
                examTitle, courseTitle, subjectSubtitle, seriesLabel, series, availableSeries,
                timeEn, timeHi, maxMarksEn, maxMarksHi, invigilatorLabelEn, invigilatorLabelHi,
                candidateHeadingEn, candidateHeadingHi, candidateFields,
                frontInstructionsTitleEn, frontInstructionsTitleHi, frontInstructions,
                frontFooterNoteEn, frontFooterNoteHi, frontCustomBlocks,
                backShowQrCode, backInstructionsTitleEn, backInstructionsTitleHi,
                backInstructionsBeforeExample, showOmrExample, omrExampleTitleEn, omrExampleTitleHi,
                omrExampleNoteEn, omrExampleNoteHi, backInstructionsAfterExample, backCustomBlocks,
                seriesOverrides, null, null, null, null
        );
    }

    /** Optional per-series instruction/booklet overrides keyed by series letter (e.g. "A", "B", "C", "D"). */
    public record SeriesOverrides(
            String bookletNumber,
            List<InstructionItem> frontInstructions,
            String frontFooterNoteEn,
            String frontFooterNoteHi,
            List<InstructionItem> backInstructionsBeforeExample,
            List<InstructionItem> backInstructionsAfterExample
    ) {
    }

    public record CandidateFieldItem(String id, String labelEn, String labelHi, boolean fullWidth) {
    }

    public record InstructionItem(String number, String en, String hi) {
    }

    public record CustomTextBlock(String id, String label, String text, String align, double fontSize, boolean bold) {
    }

    /** Normalized copy ensuring non-null lists and a valid A/B/C/D series value. */
    public CoverPageDesign normalized() {
        List<String> seriesList = (availableSeries == null || availableSeries.isEmpty())
                ? List.of("A", "B", "C", "D")
                : availableSeries.stream()
                .filter(s -> s != null && !s.isBlank())
                .map(s -> s.trim().toUpperCase())
                .distinct()
                .toList();
        if (seriesList.isEmpty()) {
            seriesList = List.of("A", "B", "C", "D");
        }
        String activeSeries = (series == null || series.isBlank()) ? seriesList.get(0) : series.trim().toUpperCase();
        Map<String, SeriesOverrides> cleanOverrides = new LinkedHashMap<>();
        if (seriesOverrides != null) {
            seriesOverrides.forEach((k, v) -> {
                if (k != null && !k.isBlank() && v != null) {
                    cleanOverrides.put(k.trim().toUpperCase(), v);
                }
            });
        }
        int resolvedFrontCount = frontCoverPageCount != null
                ? Math.max(0, frontCoverPageCount)
                : (frontPages != null && !frontPages.isEmpty() ? frontPages.size() : 1);
        int resolvedBackCount = backCoverPageCount != null
                ? Math.max(0, backCoverPageCount)
                : (backPages != null && !backPages.isEmpty() ? backPages.size() : 1);

        CoverPageDesign base = new CoverPageDesign(
                bilingual,
                showQrCode,
                nz(paperCode),
                nz(bookletNumberLabel),
                nz(bookletNumber),
                showWatermark,
                nz(examTitle),
                nz(courseTitle),
                nz(subjectSubtitle),
                nz(seriesLabel),
                activeSeries,
                seriesList,
                nz(timeEn),
                nz(timeHi),
                nz(maxMarksEn),
                nz(maxMarksHi),
                nz(invigilatorLabelEn),
                nz(invigilatorLabelHi),
                nz(candidateHeadingEn),
                nz(candidateHeadingHi),
                candidateFields == null ? List.of() : candidateFields,
                nz(frontInstructionsTitleEn),
                nz(frontInstructionsTitleHi),
                frontInstructions == null ? List.of() : frontInstructions,
                nz(frontFooterNoteEn),
                nz(frontFooterNoteHi),
                frontCustomBlocks == null ? List.of() : frontCustomBlocks,
                backShowQrCode,
                nz(backInstructionsTitleEn),
                nz(backInstructionsTitleHi),
                backInstructionsBeforeExample == null ? List.of() : backInstructionsBeforeExample,
                showOmrExample,
                nz(omrExampleTitleEn),
                nz(omrExampleTitleHi),
                nz(omrExampleNoteEn),
                nz(omrExampleNoteHi),
                backInstructionsAfterExample == null ? List.of() : backInstructionsAfterExample,
                backCustomBlocks == null ? List.of() : backCustomBlocks,
                cleanOverrides,
                resolvedFrontCount,
                resolvedBackCount,
                null,
                null
        );

        List<CoverPageItem> normFront = normalizePageList(frontPages, resolvedFrontCount, true, base);
        List<CoverPageItem> normBack = normalizePageList(backPages, resolvedBackCount, false, base);

        return new CoverPageDesign(
                base.bilingual(), base.showQrCode(), base.paperCode(), base.bookletNumberLabel(), base.bookletNumber(),
                base.showWatermark(), base.examTitle(), base.courseTitle(), base.subjectSubtitle(), base.seriesLabel(),
                base.series(), base.availableSeries(), base.timeEn(), base.timeHi(), base.maxMarksEn(), base.maxMarksHi(),
                base.invigilatorLabelEn(), base.invigilatorLabelHi(), base.candidateHeadingEn(), base.candidateHeadingHi(),
                base.candidateFields(), base.frontInstructionsTitleEn(), base.frontInstructionsTitleHi(),
                base.frontInstructions(), base.frontFooterNoteEn(), base.frontFooterNoteHi(), base.frontCustomBlocks(),
                base.backShowQrCode(), base.backInstructionsTitleEn(), base.backInstructionsTitleHi(),
                base.backInstructionsBeforeExample(), base.showOmrExample(), base.omrExampleTitleEn(),
                base.omrExampleTitleHi(), base.omrExampleNoteEn(), base.omrExampleNoteHi(),
                base.backInstructionsAfterExample(), base.backCustomBlocks(), base.seriesOverrides(),
                resolvedFrontCount, resolvedBackCount, normFront, normBack
        );
    }

    private static List<CoverPageItem> normalizePageList(List<CoverPageItem> raw, int exactCount,
                                                         boolean front, CoverPageDesign fallback) {
        int count = Math.max(0, exactCount);
        if (count == 0) {
            return List.of();
        }
        List<CoverPageItem> out = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String defaultId = (front ? "front-" : "back-") + (i + 1);
            String defaultLabel = (front ? "Front Cover " : "Back Cover ") + (i + 1);
            if (raw != null && i < raw.size() && raw.get(i) != null) {
                out.add(raw.get(i).normalized(defaultId, defaultLabel,
                        front ? (i == 0 ? CoverPageItem.KIND_FRONT_COVER : CoverPageItem.KIND_BLANK)
                              : (i == count - 1 ? CoverPageItem.KIND_BACK_COVER : CoverPageItem.KIND_INSTRUCTIONS)));
            } else if (i == 0) {
                out.add(front
                        ? CoverPageItem.fromFrontLegacy(fallback, defaultId, defaultLabel)
                        : CoverPageItem.fromBackLegacy(fallback, defaultId, defaultLabel));
            } else {
                out.add(CoverPageItem.blankPage(defaultId, defaultLabel, front ? "" : "FOR ROUGH WORK ONLY"));
            }
        }
        return out;
    }

    /** Returns strictly {@code count} front cover pages (truncating or padding with blank customizable pages). */
    public List<CoverPageItem> effectiveFrontPages(int count) {
        CoverPageDesign n = normalized();
        return normalizePageList(n.frontPages(), count, true, n);
    }

    /** Returns strictly {@code count} back cover pages (truncating or padding with rough-work/customizable pages). */
    public List<CoverPageItem> effectiveBackPages(int count) {
        CoverPageDesign n = normalized();
        return normalizePageList(n.backPages(), count, false, n);
    }

    /**
     * Produces a copy adapted for a specific jumbled set/series (e.g. "A", "B", "C", "D"):
     * updates the series header badge, applies any explicit per-series overrides, substitutes
     * {@code {{SERIES}}}/{@code {{HEADER}}}/{@code {{FOOTER}}}/{@code {{PAPER_CODE}}}/{@code {{BOOKLET_NO}}}
     * tokens, and automatically swaps references like "Series A", "Set A", "सीरीज A", "सेट A",
     * or "श्रृंखला A" when the base design targets a different series letter.
     */
    public CoverPageDesign forSeries(String targetSeries, String header, String footer) {
        CoverPageDesign base = normalized();
        String baseSeries = base.series();
        String effectiveSeries = (targetSeries == null || targetSeries.isBlank())
                ? baseSeries
                : targetSeries.trim().toUpperCase();
        SeriesOverrides ov = base.seriesOverrides().get(effectiveSeries);

        String effectiveBookletNo = (ov != null && ov.bookletNumber() != null && !ov.bookletNumber().isBlank())
                ? ov.bookletNumber().trim()
                : base.bookletNumber();
        List<InstructionItem> effFrontInst = (ov != null && ov.frontInstructions() != null && !ov.frontInstructions().isEmpty())
                ? ov.frontInstructions()
                : base.frontInstructions();
        String effFrontFooterEn = (ov != null && ov.frontFooterNoteEn() != null && !ov.frontFooterNoteEn().isBlank())
                ? ov.frontFooterNoteEn()
                : base.frontFooterNoteEn();
        String effFrontFooterHi = (ov != null && ov.frontFooterNoteHi() != null && !ov.frontFooterNoteHi().isBlank())
                ? ov.frontFooterNoteHi()
                : base.frontFooterNoteHi();
        List<InstructionItem> effBackBefore = (ov != null && ov.backInstructionsBeforeExample() != null && !ov.backInstructionsBeforeExample().isEmpty())
                ? ov.backInstructionsBeforeExample()
                : base.backInstructionsBeforeExample();
        List<InstructionItem> effBackAfter = (ov != null && ov.backInstructionsAfterExample() != null && !ov.backInstructionsAfterExample().isEmpty())
                ? ov.backInstructionsAfterExample()
                : base.backInstructionsAfterExample();

        String hdr = header == null ? "" : header.trim();
        String ftr = footer == null ? "" : footer.trim();

        List<CoverPageItem> adaptedFrontPages = adaptPageItems(base.frontPages(), baseSeries, effectiveSeries, hdr, ftr,
                base.paperCode(), effectiveBookletNo, ov, true);
        List<CoverPageItem> adaptedBackPages = adaptPageItems(base.backPages(), baseSeries, effectiveSeries, hdr, ftr,
                base.paperCode(), effectiveBookletNo, ov, false);

        return new CoverPageDesign(
                base.bilingual(),
                base.showQrCode(),
                adapt(base.paperCode(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(base.bookletNumberLabel(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(effectiveBookletNo, baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                base.showWatermark(),
                adapt(base.examTitle(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(base.courseTitle(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(base.subjectSubtitle(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(base.seriesLabel(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                effectiveSeries,
                base.availableSeries(),
                adapt(base.timeEn(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(base.timeHi(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(base.maxMarksEn(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(base.maxMarksHi(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(base.invigilatorLabelEn(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(base.invigilatorLabelHi(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(base.candidateHeadingEn(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(base.candidateHeadingHi(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                base.candidateFields(),
                adapt(base.frontInstructionsTitleEn(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(base.frontInstructionsTitleHi(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adaptInstructions(effFrontInst, baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(effFrontFooterEn, baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(effFrontFooterHi, baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adaptBlocks(base.frontCustomBlocks(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                base.backShowQrCode(),
                adapt(base.backInstructionsTitleEn(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(base.backInstructionsTitleHi(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adaptInstructions(effBackBefore, baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                base.showOmrExample(),
                adapt(base.omrExampleTitleEn(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(base.omrExampleTitleHi(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(base.omrExampleNoteEn(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adapt(base.omrExampleNoteHi(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adaptInstructions(effBackAfter, baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                adaptBlocks(base.backCustomBlocks(), baseSeries, effectiveSeries, hdr, ftr, base.paperCode(), effectiveBookletNo),
                base.seriesOverrides(),
                base.frontCoverPageCount(),
                base.backCoverPageCount(),
                adaptedFrontPages,
                adaptedBackPages
        );
    }

    private static List<CoverPageItem> adaptPageItems(List<CoverPageItem> pages, String baseSeries,
                                                      String effectiveSeries, String header, String footer,
                                                      String fallbackPaperCode, String fallbackBookletNo,
                                                      SeriesOverrides ov, boolean front) {
        if (pages == null || pages.isEmpty()) {
            return List.of();
        }
        List<CoverPageItem> out = new ArrayList<>(pages.size());
        for (int i = 0; i < pages.size(); i++) {
            CoverPageItem p = pages.get(i);
            String pc = p.paperCode().isBlank() ? fallbackPaperCode : p.paperCode();
            String bn = (i == 0 && ov != null && ov.bookletNumber() != null && !ov.bookletNumber().isBlank())
                    ? ov.bookletNumber().trim()
                    : (p.bookletNumber().isBlank() ? fallbackBookletNo : p.bookletNumber());
            List<InstructionItem> before = (front && i == 0 && ov != null && ov.frontInstructions() != null && !ov.frontInstructions().isEmpty())
                    ? ov.frontInstructions()
                    : (!front && i == 0 && ov != null && ov.backInstructionsBeforeExample() != null && !ov.backInstructionsBeforeExample().isEmpty())
                    ? ov.backInstructionsBeforeExample()
                    : p.instructionsBeforeExample();
            List<InstructionItem> after = (!front && i == 0 && ov != null && ov.backInstructionsAfterExample() != null && !ov.backInstructionsAfterExample().isEmpty())
                    ? ov.backInstructionsAfterExample()
                    : p.instructionsAfterExample();
            String fnEn = (front && i == 0 && ov != null && ov.frontFooterNoteEn() != null && !ov.frontFooterNoteEn().isBlank())
                    ? ov.frontFooterNoteEn() : p.footerNoteEn();
            String fnHi = (front && i == 0 && ov != null && ov.frontFooterNoteHi() != null && !ov.frontFooterNoteHi().isBlank())
                    ? ov.frontFooterNoteHi() : p.footerNoteHi();

            out.add(new CoverPageItem(
                    p.id(), p.label(), p.kind(),
                    p.showQrCode(), p.showWatermark(), p.showHeader(), p.showCandidateBox(), p.showOmrExample(),
                    adapt(p.paperCode(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.bookletNumberLabel(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(bn, baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.examTitle(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.courseTitle(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.subjectSubtitle(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.seriesLabel(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.timeEn(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.timeHi(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.maxMarksEn(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.maxMarksHi(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.invigilatorLabelEn(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.invigilatorLabelHi(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.candidateHeadingEn(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.candidateHeadingHi(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    p.candidateFields(),
                    adapt(p.instructionsTitleEn(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.instructionsTitleHi(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adaptInstructions(before, baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.omrExampleTitleEn(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.omrExampleTitleHi(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.omrExampleNoteEn(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.omrExampleNoteHi(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adaptInstructions(after, baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(fnEn, baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(fnHi, baseSeries, effectiveSeries, header, footer, pc, bn),
                    adaptBlocks(p.customBlocks(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adapt(p.backgroundNote(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    p.backgroundImageDataUrl(),
                    adaptLayoutElements(p.layoutElements(), baseSeries, effectiveSeries, header, footer, pc, bn),
                    adaptHeaderLines(p.headerLines(), baseSeries, effectiveSeries, header, footer, pc, bn)
            ));
        }
        return out;
    }

    private static List<CoverPageItem.HeaderLineItem> adaptHeaderLines(
            List<CoverPageItem.HeaderLineItem> lines,
            String baseSeries, String effectiveSeries, String header, String footer,
            String paperCode, String bookletNo
    ) {
        if (lines == null || lines.isEmpty()) {
            return List.of();
        }
        return lines.stream()
                .map(line -> new CoverPageItem.HeaderLineItem(
                        line.id(),
                        line.key(),
                        line.label(),
                        adapt(line.text(), baseSeries, effectiveSeries, header, footer, paperCode, bookletNo),
                        line.fontSize(),
                        line.bold(),
                        line.align()
                ))
                .toList();
    }

    private static List<CoverPageItem.PositionedTextElement> adaptLayoutElements(
            List<CoverPageItem.PositionedTextElement> elements,
            String baseSeries, String effectiveSeries, String header, String footer,
            String paperCode, String bookletNo
    ) {
        if (elements == null || elements.isEmpty()) {
            return List.of();
        }
        return elements.stream()
                .map(el -> {
                    String nextText = adapt(el.text(), baseSeries, effectiveSeries, header, footer, paperCode, bookletNo);
                    if (!baseSeries.isBlank() && !effectiveSeries.equalsIgnoreCase(baseSeries)) {
                        String trimmed = nextText.trim();
                        if (trimmed.equalsIgnoreCase(baseSeries) && el.fontSize() >= 18.0) {
                            nextText = effectiveSeries;
                        } else if (trimmed.contains("\\" + baseSeries + "\\")) {
                            nextText = nextText.replace("\\" + baseSeries + "\\", "\\" + effectiveSeries + "\\");
                        }
                    }
                    return new CoverPageItem.PositionedTextElement(
                            el.id(), el.x(), el.y(), el.w(), el.h(), el.pageWidth(), el.pageHeight(),
                            nextText, el.fontSize(), el.bold(), el.italic(), el.align(), el.color(), el.rotation()
                    );
                })
                .toList();
    }

    private static List<InstructionItem> adaptInstructions(List<InstructionItem> items, String baseSeries,
                                                           String effectiveSeries, String header, String footer,
                                                           String paperCode, String bookletNo) {
        return items.stream()
                .map(i -> new InstructionItem(
                        i.number(),
                        adapt(i.en(), baseSeries, effectiveSeries, header, footer, paperCode, bookletNo),
                        adapt(i.hi(), baseSeries, effectiveSeries, header, footer, paperCode, bookletNo)
                ))
                .toList();
    }

    private static List<CustomTextBlock> adaptBlocks(List<CustomTextBlock> blocks, String baseSeries,
                                                     String effectiveSeries, String header, String footer,
                                                     String paperCode, String bookletNo) {
        return blocks.stream()
                .map(b -> new CustomTextBlock(
                        b.id(),
                        b.label(),
                        adapt(b.text(), baseSeries, effectiveSeries, header, footer, paperCode, bookletNo),
                        b.align(),
                        b.fontSize(),
                        b.bold()
                ))
                .toList();
    }

    private static String adapt(String text, String baseSeries, String effectiveSeries,
                                String header, String footer, String paperCode, String bookletNo) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String result = text
                .replace("{{SERIES}}", effectiveSeries)
                .replace("{SERIES}", effectiveSeries)
                .replace("{{HEADER}}", header)
                .replace("{HEADER}", header)
                .replace("{{FOOTER}}", footer)
                .replace("{FOOTER}", footer)
                .replace("{{PAPER_CODE}}", nz(paperCode))
                .replace("{PAPER_CODE}", nz(paperCode))
                .replace("{{BOOKLET_NO}}", nz(bookletNo))
                .replace("{BOOKLET_NO}", nz(bookletNo));
        if (!baseSeries.isBlank() && !effectiveSeries.equalsIgnoreCase(baseSeries)) {
            String quotedBase = Pattern.quote(baseSeries);
            Pattern enPattern = Pattern.compile(
                    "(?i)\\b(question\\s+booklet\\s+series|booklet\\s+series|series|set)(\\s*[-:]?\\s*)" + quotedBase + "\\b");
            result = enPattern.matcher(result).replaceAll("$1$2" + Matcher.quoteReplacement(effectiveSeries));
            Pattern hiPattern = Pattern.compile(
                    "(सीरीज|सेट|श्रृंखला)(\\s*[-:]?\\s*)" + quotedBase + "(?![A-Za-z0-9])");
            result = hiPattern.matcher(result).replaceAll("$1$2" + Matcher.quoteReplacement(effectiveSeries));
        }
        return result;
    }

    private static String nz(String value) {
        return value == null ? "" : value;
    }

    /** Mirrors {@code frontPages[0]} and {@code backPages[0]} into legacy flat fields for full backwards compatibility. */
    public CoverPageDesign withSyncedLegacyFields() {
        CoverPageDesign n = normalized();
        CoverPageItem f0 = n.frontPages().isEmpty() ? null : n.frontPages().get(0);
        CoverPageItem b0 = n.backPages().isEmpty() ? null : n.backPages().get(0);
        return new CoverPageDesign(
                n.bilingual(),
                f0 != null ? f0.showQrCode() : n.showQrCode(),
                f0 != null ? f0.paperCode() : n.paperCode(),
                f0 != null ? f0.bookletNumberLabel() : n.bookletNumberLabel(),
                f0 != null ? f0.bookletNumber() : n.bookletNumber(),
                f0 != null ? f0.showWatermark() : n.showWatermark(),
                f0 != null ? f0.examTitle() : n.examTitle(),
                f0 != null ? f0.courseTitle() : n.courseTitle(),
                f0 != null ? f0.subjectSubtitle() : n.subjectSubtitle(),
                f0 != null ? f0.seriesLabel() : n.seriesLabel(),
                n.series(),
                n.availableSeries(),
                f0 != null ? f0.timeEn() : n.timeEn(),
                f0 != null ? f0.timeHi() : n.timeHi(),
                f0 != null ? f0.maxMarksEn() : n.maxMarksEn(),
                f0 != null ? f0.maxMarksHi() : n.maxMarksHi(),
                f0 != null ? f0.invigilatorLabelEn() : n.invigilatorLabelEn(),
                f0 != null ? f0.invigilatorLabelHi() : n.invigilatorLabelHi(),
                f0 != null ? f0.candidateHeadingEn() : n.candidateHeadingEn(),
                f0 != null ? f0.candidateHeadingHi() : n.candidateHeadingHi(),
                f0 != null ? f0.candidateFields() : n.candidateFields(),
                f0 != null ? f0.instructionsTitleEn() : n.frontInstructionsTitleEn(),
                f0 != null ? f0.instructionsTitleHi() : n.frontInstructionsTitleHi(),
                f0 != null ? f0.instructionsBeforeExample() : n.frontInstructions(),
                f0 != null ? f0.footerNoteEn() : n.frontFooterNoteEn(),
                f0 != null ? f0.footerNoteHi() : n.frontFooterNoteHi(),
                f0 != null ? f0.customBlocks() : n.frontCustomBlocks(),
                b0 != null ? b0.showQrCode() : n.backShowQrCode(),
                b0 != null ? b0.instructionsTitleEn() : n.backInstructionsTitleEn(),
                b0 != null ? b0.instructionsTitleHi() : n.backInstructionsTitleHi(),
                b0 != null ? b0.instructionsBeforeExample() : n.backInstructionsBeforeExample(),
                b0 != null ? b0.showOmrExample() : n.showOmrExample(),
                b0 != null ? b0.omrExampleTitleEn() : n.omrExampleTitleEn(),
                b0 != null ? b0.omrExampleTitleHi() : n.omrExampleTitleHi(),
                b0 != null ? b0.omrExampleNoteEn() : n.omrExampleNoteEn(),
                b0 != null ? b0.omrExampleNoteHi() : n.omrExampleNoteHi(),
                b0 != null ? b0.instructionsAfterExample() : n.backInstructionsAfterExample(),
                b0 != null ? b0.customBlocks() : n.backCustomBlocks(),
                n.seriesOverrides(),
                n.frontCoverPageCount(),
                n.backCoverPageCount(),
                n.frontPages(),
                n.backPages()
        );
    }

    /** Starter design modeled directly after the university bilingual MCQ booklet reference cover. */
    public static CoverPageDesign defaultBooklet(String paperCode, String examTitle, String subjectSubtitle) {
        return new CoverPageDesign(
                true,
                true,
                paperCode != null && !paperCode.isBlank() ? paperCode : "280101",
                "Question Booklet Number",
                "100001",
                true,
                examTitle != null && !examTitle.isBlank() ? examTitle : "B.Sc./B.Com. II Semester Examination",
                "CO-CURRICULAR COURSE",
                subjectSubtitle != null && !subjectSubtitle.isBlank() ? subjectSubtitle : "(First Aid and Health)",
                "Question Booklet Series",
                "A",
                List.of("A", "B", "C", "D"),
                "Time : 2 Hours",
                "समय : 2 घण्टे",
                "Maximum Marks : 75",
                "अधिकतम अंक : 75",
                "Signature of Invigilator",
                "कक्ष निरीक्षक के हस्ताक्षर",
                "(To be filled in by the Candidate",
                "निम्न पूर्तियाँ परीक्षार्थी स्वयं भरें)",
                List.of(
                        new CandidateFieldItem("roll-fig", "Roll No. (in figures)", "अनुक्रमांक (अंकों में)", false),
                        new CandidateFieldItem("roll-words", "Roll No. (in words)", "अनुक्रमांक (शब्दों में)", false),
                        new CandidateFieldItem("enrol", "Enrolment No. (in figures)", "नामांकन संख्या (अंकों में)", false),
                        new CandidateFieldItem("centre", "Name of Exam Centre", "परीक्षा केन्द्र का नाम", true)
                ),
                "INSTRUCTIONS TO THE CANDIDATE",
                "परीक्षार्थियों के लिए निर्देश",
                List.of(
                        new InstructionItem("1",
                                "Do not open the booklet unless you are asked to do so.",
                                "प्रश्न-पुस्तिका को तब तक न खोलें जब तक आपसे कहा न जाए।"),
                        new InstructionItem("2",
                                "The booklet contains 100 questions. Examinee is required to answer all 100 questions in the OMR Answer-Sheet provided and not in the question booklet. All questions carry equal marks.",
                                "प्रश्न-पुस्तिका में 100 प्रश्न हैं। परीक्षार्थी को सभी 100 प्रश्नों के उत्तर केवल दी गई OMR आन्सर-शीट पर ही हल करने हैं, प्रश्न-पुस्तिका पर नहीं। सभी प्रश्नों के अंक समान हैं।"),
                        new InstructionItem("3",
                                "Examine the Booklet and the OMR Answer-Sheet very carefully before you proceed. Faulty question booklet due to missing or duplicate pages/questions or having any other discrepancy should be got immediately replaced.",
                                "प्रश्नों के उत्तर अंकित करने से पूर्व प्रश्न-पुस्तिका तथा OMR आन्सर-शीट को सावधानीपूर्वक देख लें। दोषपूर्ण प्रश्न-पुस्तिका जिसमें कुछ भाग छपने से छूट गए हों या प्रश्न एक से अधिक बार छप गए हों या उसमें किसी अन्य प्रकार की कमी हो, उसे तुरन्त बदल लें।")
                ),
                "Remaining Instructions on last page",
                "(शेष निर्देश अन्तिम पृष्ठ पर)",
                List.of(),
                true,
                "",
                "",
                List.of(
                        new InstructionItem("4",
                                "Four alternative answers are mentioned for each question as A, B, C & D in the booklet. The candidate has to choose the most correct/appropriate answer and mark the same in the OMR Answer-Sheet as per the direction:",
                                "प्रश्न-पुस्तिका में प्रत्येक प्रश्न के चार संभावित उत्तर A, B, C तथा D हैं। परीक्षार्थी को उन चारों विकल्पों में से एक सबसे सही अथवा उपयुक्त उत्तर छाँटना है। उत्तर को OMR आन्सर-शीट में सम्बन्धित प्रश्न संख्या में निम्न प्रकार भरना है:")
                ),
                true,
                "Example :",
                "उदाहरण :",
                "Illegible answers with cutting or over-writing or half filled circle will be cancelled.",
                "अपठित उत्तर या ऐसे उत्तर जिन्हें काटा या बदला गया है, या गोले में आधा भरकर दिया गया उत्तर निरस्त कर दिया जाएगा।",
                List.of(
                        new InstructionItem("5",
                                "In case the candidate does not fill the appropriate circle in the OMR Answer-Sheet and leave blank, 'Zero' mark will be given.",
                                "यदि परीक्षार्थी OMR आन्सर-शीट में उपयुक्त गोले को नहीं भरता है और आन्सर-शीट को खाली छोड़ देता है, तो 'शून्य' अंक प्रदान किया जाएगा।"),
                        new InstructionItem("6",
                                "The candidate has to mark answers on the OMR Answer-Sheet with black or blue ball point pen only carefully as per directions.",
                                "अभ्यर्थी को प्रश्नों के उत्तर OMR आन्सर-शीट पर केवल काले या नीले बाल प्वॉइंट पेन से सतर्कतापूर्वक निर्देशानुसार अंकित करने होंगे।"),
                        new InstructionItem("7",
                                "There will be no negative marking.",
                                "निगेटिव मार्किंग नहीं है।"),
                        new InstructionItem("8",
                                "Examinee, please handover the original Answer-Sheet along with University Copy to the invigilator before leaving the examination hall. Candidate can carry the Candidate's Copy and used Question Booklet with him.",
                                "परीक्षार्थी मूल उत्तर-पत्रक तथा वि.वि. प्रति परीक्षा भवन छोड़ने से पहले कक्ष निरीक्षक को सौंप दें। अभ्यर्थी अपने साथ अभ्यर्थी प्रति एवं प्रयुक्त प्रश्न-पुस्तिका ले जा सकते हैं।"),
                        new InstructionItem("9",
                                "Rough-work, if any, should be done on the blank page provided for the purpose at the end of booklet.",
                                "कोई भी रफ-कार्य, प्रश्न-पुस्तिका के अन्त में, रफ-कार्य के लिए दिए खाली पेज पर ही किया जाना चाहिए।"),
                        new InstructionItem("10",
                                "Write your Roll Number and other required details in the space provided on the title page of the booklet and on the OMR Answer-Sheet with ball point pen. Do not use lead pencil.",
                                "प्रश्न-पुस्तिका के मुखपृष्ठ पर तथा OMR आन्सर-शीट पर निर्धारित स्थान में अनुक्रमांक तथा अन्य विवरण बाल प्वॉइंट पेन से ही भरें। पेन्सिल का प्रयोग न करें।"),
                        new InstructionItem("11",
                                "To bring and use log-book, calculator, pager, smart watch & cellular phone in examination hall is prohibited.",
                                "परीक्षा कक्ष में लॉग-बुक, कैलकुलेटर, पेजर, स्मार्ट घड़ी तथा सेल्युलर फोन ले जाना तथा उसका उपयोग करना वर्जित है।")
                ),
                List.of(),
                Map.of()
        );
    }
}
