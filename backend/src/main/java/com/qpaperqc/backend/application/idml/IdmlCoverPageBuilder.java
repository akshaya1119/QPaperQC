package com.qpaperqc.backend.application.idml;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * Generates real A4 InDesign IDML front and back booklet cover pages from a {@link CoverPageDesign}
 * (single-page or strictly bounded multi-page {@code frontPages}/{@code backPages} with automatic
 * overflow distribution across consecutive pages in the same section and graceful compaction on the
 * final page so the total page count is never exceeded).
 *
 * <p>Every story uses {@code ParagraphStyle/$ID/NormalParagraphStyle}, {@code cvr}-prefixed story
 * IDs, and avoids literal tabs after numbered prefixes so {@link IdmlPackageReader} never mistakes
 * cover instructions or candidate fields for question stems.
 */
final class IdmlCoverPageBuilder {

    private static final double PAGE_TX = IdmlTemplateGenerator.PAGE_TX;
    private static final double PAGE_TY = IdmlTemplateGenerator.PAGE_TY;
    private static final double PAGE_W = IdmlTemplateGenerator.PAGE_WIDTH;
    private static final double PAGE_H = IdmlTemplateGenerator.PAGE_HEIGHT;

    private static final double COVER_MARGIN_X = 36.0;
    private static final double COVER_MARGIN_TOP = 34.0;
    private static final double COVER_MARGIN_BOTTOM = 32.0;
    private static final double COVER_W = PAGE_W - 2 * COVER_MARGIN_X; // 523.28 pt
    private static final double USABLE_H = PAGE_H - COVER_MARGIN_TOP - COVER_MARGIN_BOTTOM; // 775.89 pt
    private static final double COL_GAP = 16.0;
    private static final double HALF_W = (COVER_W - COL_GAP) / 2.0;
    private static final double MIN_COMPACT_SCALE = 0.72;

    private static final String COLOR_BLACK = "Color/Black";
    private static final String COLOR_RED = "Color/C=15 M=100 Y=100 K=0";
    private static final String FONT_EN = IdmlTemplateGenerator.ENGLISH_FONT;
    private static final String FONT_HI = "Adobe Devanagari";

    private IdmlCoverPageBuilder() {
    }

    /** Backwards-compatible single front cover page renderer. */
    static String buildFrontCoverFrames(CoverPageDesign raw, Function<String, String> nextId,
                                        TreeMap<String, byte[]> files, List<String> allStoryIds) {
        CoverPageDesign d = raw.normalized();
        CoverPageItem item = d.frontPages().isEmpty()
                ? CoverPageItem.fromFrontLegacy(d, "front-1", "Front Cover 1")
                : d.frontPages().get(0);
        return buildPageFrames(item, d.bilingual(), d.series(), 1.0, nextId, files, allStoryIds);
    }

    /** Backwards-compatible single back cover page renderer. */
    static String buildBackCoverFrames(CoverPageDesign raw, Function<String, String> nextId,
                                       TreeMap<String, byte[]> files, List<String> allStoryIds) {
        CoverPageDesign d = raw.normalized();
        CoverPageItem item = d.backPages().isEmpty()
                ? CoverPageItem.fromBackLegacy(d, "back-1", "Back Cover 1")
                : d.backPages().get(0);
        return buildPageFrames(item, d.bilingual(), d.series(), 1.0, nextId, files, allStoryIds);
    }

    /**
     * Renders strictly {@code pages.size()} A4 IDML page frame blobs. Any overflowing instructions
     * or custom text blocks flow seamlessly onto the next defined page in {@code pages} (never
     * creating extra pages); on the final page, content is compacted down to {@link #MIN_COMPACT_SCALE}
     * if needed so nothing clips or overlaps.
     */
    static List<String> buildPagesFrames(List<CoverPageItem> pages, boolean bilingual, String series,
                                         Function<String, String> nextId, TreeMap<String, byte[]> files,
                                         List<String> allStoryIds) {
        if (pages == null || pages.isEmpty()) {
            return List.of();
        }
        List<CoverPageItem> flowed = distributeOverflow(pages, bilingual);
        List<String> result = new ArrayList<>(flowed.size());
        for (CoverPageItem item : flowed) {
            double rawH = estimatePageHeight(item, bilingual, 1.0);
            double scale = rawH > USABLE_H
                    ? Math.max(MIN_COMPACT_SCALE, USABLE_H / rawH)
                    : 1.0;
            result.add(buildPageFrames(item, bilingual, series, scale, nextId, files, allStoryIds));
        }
        return result;
    }

    /** Distributes overflowing instructions and custom text blocks forward across existing pages only. */
    private static List<CoverPageItem> distributeOverflow(List<CoverPageItem> source, boolean bilingual) {
        List<CoverPageItem> working = new ArrayList<>(source.size());
        for (CoverPageItem p : source) {
            working.add(copyItem(p));
        }
        for (int i = 0; i < working.size() - 1; i++) {
            CoverPageItem cur = working.get(i);
            if (cur.isExactLayout() || estimatePageHeight(cur, bilingual, 1.0) <= USABLE_H) {
                continue;
            }
            CoverPageItem next = working.get(i + 1);
            if (next.isExactLayout()) {
                continue;
            }
            List<CoverPageDesign.CustomTextBlock> curBlocks = new ArrayList<>(cur.customBlocks());
            List<CoverPageDesign.InstructionItem> curAfter = new ArrayList<>(cur.instructionsAfterExample());
            List<CoverPageDesign.InstructionItem> curBefore = new ArrayList<>(cur.instructionsBeforeExample());

            List<CoverPageDesign.CustomTextBlock> overflowBlocks = new ArrayList<>();
            List<CoverPageDesign.InstructionItem> overflowAfter = new ArrayList<>();
            List<CoverPageDesign.InstructionItem> overflowBefore = new ArrayList<>();

            while (estimatePageHeight(cur, bilingual, 1.0) > USABLE_H) {
                if (!curBlocks.isEmpty()) {
                    overflowBlocks.add(0, curBlocks.remove(curBlocks.size() - 1));
                } else if (!curAfter.isEmpty()) {
                    overflowAfter.add(0, curAfter.remove(curAfter.size() - 1));
                } else if (!curBefore.isEmpty()) {
                    overflowBefore.add(0, curBefore.remove(curBefore.size() - 1));
                } else {
                    break;
                }
                cur = withLists(cur, curBefore, curAfter, curBlocks);
            }
            working.set(i, cur);

            if (!overflowBlocks.isEmpty() || !overflowAfter.isEmpty() || !overflowBefore.isEmpty()) {
                List<CoverPageDesign.InstructionItem> nextBefore = new ArrayList<>(overflowBefore);
                nextBefore.addAll(next.instructionsBeforeExample());
                List<CoverPageDesign.InstructionItem> nextAfter = new ArrayList<>(overflowAfter);
                nextAfter.addAll(next.instructionsAfterExample());
                List<CoverPageDesign.CustomTextBlock> nextBlocks = new ArrayList<>(overflowBlocks);
                nextBlocks.addAll(next.customBlocks());
                working.set(i + 1, withLists(next, nextBefore, nextAfter, nextBlocks));
            }
        }
        return working;
    }

    private static CoverPageItem copyItem(CoverPageItem p) {
        return withLists(p, new ArrayList<>(p.instructionsBeforeExample()),
                new ArrayList<>(p.instructionsAfterExample()), new ArrayList<>(p.customBlocks()));
    }

    private static CoverPageItem withLists(CoverPageItem p,
                                           List<CoverPageDesign.InstructionItem> before,
                                           List<CoverPageDesign.InstructionItem> after,
                                           List<CoverPageDesign.CustomTextBlock> blocks) {
        return new CoverPageItem(
                p.id(), p.label(), p.kind(),
                p.showQrCode(), p.showWatermark(), p.showHeader(), p.showCandidateBox(), p.showOmrExample(),
                p.paperCode(), p.bookletNumberLabel(), p.bookletNumber(),
                p.examTitle(), p.courseTitle(), p.subjectSubtitle(), p.seriesLabel(),
                p.timeEn(), p.timeHi(), p.maxMarksEn(), p.maxMarksHi(),
                p.invigilatorLabelEn(), p.invigilatorLabelHi(),
                p.candidateHeadingEn(), p.candidateHeadingHi(), p.candidateFields(),
                p.instructionsTitleEn(), p.instructionsTitleHi(), before,
                p.omrExampleTitleEn(), p.omrExampleTitleHi(), p.omrExampleNoteEn(), p.omrExampleNoteHi(),
                after, p.footerNoteEn(), p.footerNoteHi(), blocks, p.backgroundNote(),
                p.backgroundImageDataUrl(), p.layoutElements(), p.headerLines()
        );
    }

    static double estimatePageHeight(CoverPageItem d, boolean bilingual, double scale) {
        if (d.isExactLayout()) {
            return 0.0;
        }
        double h = 0.0;
        if (d.showQrCode() || (!d.bookletNumber().isBlank() && d.showHeader())) {
            h += (d.showQrCode() ? 60.0 : 28.0) * scale;
        }
        if (d.showHeader()) {
            h += 96.0 * scale;
        }
        if (d.showCandidateBox()) {
            h += 32.0 * scale;
            double candRows = 0;
            for (CoverPageDesign.CandidateFieldItem f : d.candidateFields()) {
                candRows += (bilingual && f.labelHi() != null && !f.labelHi().isBlank() ? 38.0 : 28.0) * scale;
            }
            h += Math.max(candRows, 118.0 * scale) + 12.0 * scale;
        }
        boolean hasInstHeader = !d.instructionsTitleEn().isBlank() || (bilingual && !d.instructionsTitleHi().isBlank());
        if (hasInstHeader) {
            h += 22.0 * scale;
        }
        h += estimateInstructionsHeight(d.instructionsBeforeExample(), bilingual, 9.1 * scale, 12.8 * scale, scale);
        if (d.showOmrExample()) {
            h += 102.0 * scale;
            if (!d.omrExampleNoteEn().isBlank() || (bilingual && !d.omrExampleNoteHi().isBlank())) {
                double w = bilingual ? HALF_W : COVER_W;
                double nEn = estimateBoxHeight(d.omrExampleNoteEn(), w, 8.8 * scale, 12.0 * scale);
                double nHi = bilingual ? estimateBoxHeight(d.omrExampleNoteHi(), w, 8.8 * scale, 12.0 * scale) : 0;
                h += Math.max(nEn, nHi) + 8.0 * scale;
            }
        }
        h += estimateInstructionsHeight(d.instructionsAfterExample(), bilingual, 8.8 * scale, 12.2 * scale, scale);
        for (CoverPageDesign.CustomTextBlock b : d.customBlocks()) {
            if (b.text() == null || b.text().isBlank()) continue;
            double fs = (b.fontSize() > 0 ? Math.min(28.0, Math.max(7.0, b.fontSize())) : 10.0) * scale;
            double ld = Math.max(fs + 3.0 * scale, fs * 1.3);
            h += estimateBoxHeight(b.text(), COVER_W, fs, ld) + 6.0 * scale;
        }
        if (!d.footerNoteEn().isBlank() || (bilingual && !d.footerNoteHi().isBlank())) {
            h += 28.0 * scale;
        }
        return h;
    }

    private static double estimateInstructionsHeight(List<CoverPageDesign.InstructionItem> items, boolean bilingual,
                                                     double fontSize, double leading, double scale) {
        if (items == null || items.isEmpty()) {
            return 0;
        }
        double h = 0;
        for (CoverPageDesign.InstructionItem item : items) {
            String prefix = (item.number() == null || item.number().isBlank()) ? "" : item.number().trim() + ". ";
            String en = prefix + (item.en() == null ? "" : item.en().trim());
            if (bilingual) {
                String hi = prefix + (item.hi() == null ? "" : item.hi().trim());
                h += Math.max(estimateBoxHeight(en, HALF_W, fontSize, leading),
                        estimateBoxHeight(hi, HALF_W, fontSize + 0.3, leading)) + 6.0 * scale;
            } else {
                h += estimateBoxHeight(en, COVER_W, fontSize, leading) + 6.0 * scale;
            }
        }
        return h;
    }

    static String buildPageFrames(CoverPageItem d, boolean bilingual, String series, double scale,
                                  Function<String, String> nextId, TreeMap<String, byte[]> files,
                                  List<String> allStoryIds) {
        StringBuilder out = new StringBuilder();
        double left = PAGE_TX + COVER_MARGIN_X;
        double top = PAGE_TY + COVER_MARGIN_TOP;
        double y = top;

        if (d.isExactLayout()) {
            return buildExactLayoutFrames(d, nextId, files, allStoryIds);
        }

        if (d.isEffectivelyBlank()) {
            if (!d.backgroundNote().isBlank()) {
                double noteY = PAGE_TY + PAGE_H / 2.0 - 12.0;
                out.append(boxText(nextId, files, allStoryIds, left, noteY, COVER_W, 24,
                        para(d.backgroundNote(), 14.0, true, "CenterAlign", COLOR_BLACK, FONT_EN, 18.0)));
            }
            return out.toString();
        }

        // Optional vertical watermark booklet number
        if (d.showWatermark() && !d.bookletNumber().isBlank()) {
            out.append(watermarkXml(nextId, files, allStoryIds, d.bookletNumber(), left + COVER_W * 0.48, top + 300.0));
        }

        // Top row: QR placeholder centered + optional Booklet Number on right
        boolean showBookletTop = d.showHeader() && (!d.bookletNumberLabel().isBlank() || !d.bookletNumber().isBlank());
        if (d.showQrCode() || showBookletTop) {
            if (d.showQrCode()) {
                double qrSize = 54.0 * scale;
                double qrX = left + (COVER_W - qrSize) / 2.0;
                out.append(qrPlaceholderXml(nextId, qrX, y, qrSize));
            }
            if (showBookletTop) {
                double bW = 148.0;
                double bX = left + COVER_W - bW;
                StringBuilder sb = new StringBuilder();
                if (!d.bookletNumberLabel().isBlank()) {
                    sb.append(para(d.bookletNumberLabel(), 8.5 * scale, true, "RightAlign", COLOR_BLACK, FONT_EN, 11.0 * scale));
                }
                if (!d.bookletNumber().isBlank()) {
                    sb.append(para(d.bookletNumber(), 13.0 * scale, true, "RightAlign", COLOR_RED, FONT_EN, 15.0 * scale));
                }
                out.append(boxText(nextId, files, allStoryIds, bX, y + 10.0 * scale, bW, 38.0 * scale, sb.toString()));
            }
            y += (d.showQrCode() ? 60.0 : 28.0) * scale;
        }

        // Optional paper header + Series A/B/C/D box
        if (d.showHeader()) {
            String activeSeries = series == null ? "" : series.trim().toUpperCase();
            double headerW = activeSeries.isBlank() ? COVER_W : COVER_W - 122.0;
            double headerX = activeSeries.isBlank() ? left : left + 122.0;
            StringBuilder headerText = new StringBuilder();
            double headerBoxH = 82.0 * scale;
            if (d.headerLines() != null && !d.headerLines().isEmpty()) {
                double estH = 0.0;
                for (CoverPageItem.HeaderLineItem hl : d.headerLines()) {
                    if (hl.text() == null || hl.text().isBlank()) continue;
                    double fs = Math.max(7.0, Math.min(28.0, hl.fontSize() > 0 ? hl.fontSize() : 12.0)) * scale;
                    double ld = Math.max(fs + 3.0 * scale, fs * 1.28);
                    String align = switch (hl.align() == null ? "center" : hl.align().toLowerCase()) {
                        case "left" -> "LeftAlign";
                        case "right" -> "RightAlign";
                        default -> "CenterAlign";
                    };
                    String font = CoverPageFileImporter.containsDevanagari(hl.text()) ? FONT_HI : FONT_EN;
                    headerText.append(para(hl.text(), fs, hl.bold(), align, COLOR_BLACK, font, ld));
                    estH += ld + 2.0 * scale;
                }
                headerBoxH = Math.max(82.0 * scale, estH + 4.0 * scale);
            } else {
                if (!d.paperCode().isBlank()) {
                    headerText.append(para(d.paperCode(), 12.5 * scale, true, "CenterAlign", COLOR_BLACK, FONT_EN, 16.0 * scale));
                }
                if (!d.examTitle().isBlank()) {
                    headerText.append(para(d.examTitle(), 13.5 * scale, true, "CenterAlign", COLOR_BLACK, FONT_EN, 18.0 * scale));
                }
                if (!d.courseTitle().isBlank()) {
                    headerText.append(para(d.courseTitle(), 11.5 * scale, true, "CenterAlign", COLOR_BLACK, FONT_EN, 15.0 * scale));
                }
                if (!d.subjectSubtitle().isBlank()) {
                    headerText.append(para(d.subjectSubtitle(), 11.5 * scale, true, "CenterAlign", COLOR_BLACK, FONT_EN, 15.0 * scale));
                }
            }
            if (headerText.length() > 0) {
                out.append(boxText(nextId, files, allStoryIds, headerX, y, headerW, headerBoxH, headerText.toString()));
            }
            if (!activeSeries.isBlank()) {
                double sW = 108.0;
                double sH = 68.0 * scale;
                double sY = y + 12.0 * scale;
                out.append(rectXml(nextId.apply("cvr"), left, sY, sW, sH, 1.5, COLOR_BLACK, "Swatch/None"));
                String sTitle = d.seriesLabel().isBlank() ? "Question Booklet Series" : d.seriesLabel();
                out.append(boxText(nextId, files, allStoryIds, left + 4, sY + 5 * scale, sW - 8, 18 * scale,
                        para(sTitle, 7.5 * scale, false, "CenterAlign", COLOR_BLACK, FONT_EN, 9.5 * scale)));
                out.append(boxText(nextId, files, allStoryIds, left + 4, sY + 24 * scale, sW - 8, 38 * scale,
                        para(activeSeries, 26.0 * scale, true, "CenterAlign", COLOR_BLACK, FONT_EN, 30.0 * scale)));
            }
            y += Math.max(90.0 * scale, headerBoxH + 8.0 * scale);
            out.append(lineXml(nextId.apply("cvr"), left, y, left + COVER_W, y, 0.75, COLOR_BLACK));
            y += 10.0 * scale;
        }

        // Optional candidate form + Time / Max Marks / Invigilator signature
        if (d.showCandidateBox()) {
            String chLine = bilingual && !d.candidateHeadingHi().isBlank()
                    ? d.candidateHeadingEn() + " / " + d.candidateHeadingHi()
                    : d.candidateHeadingEn();
            if (!chLine.isBlank()) {
                out.append(boxText(nextId, files, allStoryIds, left, y, COVER_W, 18.0 * scale,
                        para(chLine, 9.5 * scale, true, "LeftAlign", COLOR_BLACK, FONT_EN, 13.0 * scale)));
                y += 22.0 * scale;
            }
            double formW = COVER_W * 0.64;
            double metaX = left + formW + 14.0;
            double metaW = COVER_W - formW - 14.0;
            double fy = y;
            for (CoverPageDesign.CandidateFieldItem field : d.candidateFields()) {
                StringBuilder fp = new StringBuilder();
                fp.append(para(field.labelEn(), 9.0 * scale, true, "LeftAlign", COLOR_BLACK, FONT_EN, 11.5 * scale));
                if (bilingual && field.labelHi() != null && !field.labelHi().isBlank()) {
                    fp.append(para(field.labelHi(), 9.0 * scale, false, "LeftAlign", COLOR_BLACK, FONT_HI, 11.5 * scale));
                }
                double rowH = (bilingual && field.labelHi() != null && !field.labelHi().isBlank() ? 32.0 : 22.0) * scale;
                double boxW = field.fullWidth() ? COVER_W : formW;
                out.append(boxText(nextId, files, allStoryIds, left, fy, 150, rowH, fp.toString()));
                out.append(lineXml(nextId.apply("cvr"), left + 154, fy + rowH - 8 * scale, left + boxW, fy + rowH - 8 * scale, 0.6, COLOR_BLACK));
                fy += rowH + 6.0 * scale;
            }

            double my = y + 4.0 * scale;
            if (!d.timeEn().isBlank() || (bilingual && !d.timeHi().isBlank())) {
                StringBuilder timeBuf = new StringBuilder();
                if (!d.timeEn().isBlank()) timeBuf.append(para(d.timeEn(), 9.5 * scale, true, "LeftAlign", COLOR_BLACK, FONT_EN, 12.5 * scale));
                if (bilingual && !d.timeHi().isBlank()) timeBuf.append(para(d.timeHi(), 9.5 * scale, false, "LeftAlign", COLOR_BLACK, FONT_HI, 12.5 * scale));
                out.append(lineXml(nextId.apply("cvr"), metaX, my, metaX, my + 26.0 * scale, 1.2, COLOR_BLACK));
                out.append(boxText(nextId, files, allStoryIds, metaX + 6.0, my, metaW - 6.0, 30.0 * scale, timeBuf.toString()));
                my += 40.0 * scale;
            }
            if (!d.maxMarksEn().isBlank() || (bilingual && !d.maxMarksHi().isBlank())) {
                StringBuilder marksBuf = new StringBuilder();
                if (!d.maxMarksEn().isBlank()) marksBuf.append(para(d.maxMarksEn(), 9.5 * scale, true, "LeftAlign", COLOR_BLACK, FONT_EN, 12.5 * scale));
                if (bilingual && !d.maxMarksHi().isBlank()) marksBuf.append(para(d.maxMarksHi(), 9.5 * scale, false, "LeftAlign", COLOR_BLACK, FONT_HI, 12.5 * scale));
                out.append(lineXml(nextId.apply("cvr"), metaX, my, metaX, my + 26.0 * scale, 1.2, COLOR_BLACK));
                out.append(boxText(nextId, files, allStoryIds, metaX + 6.0, my, metaW - 6.0, 30.0 * scale, marksBuf.toString()));
                my += 42.0 * scale;
            }
            double sigY = Math.max(fy - 30.0 * scale, my + 10.0 * scale);
            out.append(lineXml(nextId.apply("cvr"), metaX, sigY, metaX + metaW, sigY, 0.6, COLOR_BLACK));
            StringBuilder sigBuf = new StringBuilder();
            if (!d.invigilatorLabelEn().isBlank()) sigBuf.append(para(d.invigilatorLabelEn(), 8.5 * scale, true, "CenterAlign", COLOR_BLACK, FONT_EN, 11.0 * scale));
            if (bilingual && !d.invigilatorLabelHi().isBlank()) sigBuf.append(para(d.invigilatorLabelHi(), 8.5 * scale, false, "CenterAlign", COLOR_BLACK, FONT_HI, 11.0 * scale));
            if (sigBuf.length() > 0) {
                out.append(boxText(nextId, files, allStoryIds, metaX, sigY + 4 * scale, metaW, 28 * scale, sigBuf.toString()));
            }
            y = Math.max(fy, sigY + 34.0 * scale) + 10.0 * scale;
            out.append(lineXml(nextId.apply("cvr"), left, y, left + COVER_W, y, 0.75, COLOR_BLACK));
            y += 10.0 * scale;
        }

        // Instructions before OMR example
        double instFont = (d.showOmrExample() ? 8.9 : 9.2) * scale;
        double instLead = (d.showOmrExample() ? 12.4 : 13.0) * scale;
        y = appendInstructionsSection(out, bilingual,
                d.instructionsTitleEn(), d.instructionsTitleHi(),
                d.instructionsBeforeExample(), nextId, files, allStoryIds, left, y, instFont, instLead, scale);

        // Optional OMR bubble example
        if (d.showOmrExample()) {
            y += 5.0 * scale;
            if (bilingual) {
                y = Math.max(
                        appendOmrExampleBlock(out, nextId, files, allStoryIds, left, y, HALF_W,
                                d.omrExampleTitleEn(), "Question :", "Q.", false, scale),
                        appendOmrExampleBlock(out, nextId, files, allStoryIds, left + HALF_W + COL_GAP, y, HALF_W,
                                d.omrExampleTitleHi(), "प्रश्न :", "प्रश्न ", true, scale)
                );
                if (!d.omrExampleNoteEn().isBlank() || !d.omrExampleNoteHi().isBlank()) {
                    double hEn = estimateBoxHeight(d.omrExampleNoteEn(), HALF_W, 8.8 * scale, 12.0 * scale);
                    double hHi = estimateBoxHeight(d.omrExampleNoteHi(), HALF_W, 8.8 * scale, 12.0 * scale);
                    out.append(boxText(nextId, files, allStoryIds, left, y, HALF_W, hEn,
                            para(d.omrExampleNoteEn(), 8.8 * scale, false, "LeftAlign", COLOR_BLACK, FONT_EN, 12.0 * scale)));
                    out.append(boxText(nextId, files, allStoryIds, left + HALF_W + COL_GAP, y, HALF_W, hHi,
                            para(d.omrExampleNoteHi(), 8.8 * scale, false, "LeftAlign", COLOR_BLACK, FONT_HI, 12.0 * scale)));
                    y += Math.max(hEn, hHi) + 8.0 * scale;
                }
            } else {
                y = appendOmrExampleBlock(out, nextId, files, allStoryIds, left, y, COVER_W * 0.65,
                        d.omrExampleTitleEn(), "Question :", "Q.", false, scale);
                if (!d.omrExampleNoteEn().isBlank()) {
                    double hEn = estimateBoxHeight(d.omrExampleNoteEn(), COVER_W, 8.8 * scale, 12.0 * scale);
                    out.append(boxText(nextId, files, allStoryIds, left, y, COVER_W, hEn,
                            para(d.omrExampleNoteEn(), 8.8 * scale, false, "LeftAlign", COLOR_BLACK, FONT_EN, 12.0 * scale)));
                    y += hEn + 8.0 * scale;
                }
            }
        }

        // Instructions after OMR example
        y = appendInstructionsSection(out, bilingual, "", "",
                d.instructionsAfterExample(), nextId, files, allStoryIds, left, y, 8.8 * scale, 12.2 * scale, scale);

        // Custom text blocks
        y = appendCustomBlocks(out, d.customBlocks(), nextId, files, allStoryIds, left, y + 4.0 * scale, COVER_W, scale);

        // Footer note
        if (!d.footerNoteEn().isBlank() || (bilingual && !d.footerNoteHi().isBlank())) {
            double footerY = Math.max(y + 8.0 * scale, PAGE_TY + PAGE_H - 60.0);
            if (bilingual) {
                out.append(boxText(nextId, files, allStoryIds, left, footerY, HALF_W, 20 * scale,
                        para(d.footerNoteEn(), 9.0 * scale, true, "CenterAlign", COLOR_BLACK, FONT_EN, 12.0 * scale)));
                out.append(boxText(nextId, files, allStoryIds, left + HALF_W + COL_GAP, footerY, HALF_W, 20 * scale,
                        para(d.footerNoteHi(), 9.0 * scale, true, "CenterAlign", COLOR_BLACK, FONT_HI, 12.0 * scale)));
            } else {
                out.append(boxText(nextId, files, allStoryIds, left, footerY, COVER_W, 20 * scale,
                        para(d.footerNoteEn(), 9.0 * scale, true, "CenterAlign", COLOR_BLACK, FONT_EN, 12.0 * scale)));
            }
        }

        // If custom page had zero elements except backgroundNote, print it centered
        if (out.length() == 0 && !d.backgroundNote().isBlank()) {
            double noteY = PAGE_TY + PAGE_H / 2.0 - 12.0;
            out.append(boxText(nextId, files, allStoryIds, left, noteY, COVER_W, 24,
                    para(d.backgroundNote(), 14.0, true, "CenterAlign", COLOR_BLACK, FONT_EN, 18.0)));
        }
        return out.toString();
    }

    private static String buildExactLayoutFrames(CoverPageItem d, Function<String, String> nextId,
                                                 TreeMap<String, byte[]> files, List<String> allStoryIds) {
        StringBuilder out = new StringBuilder();
        if (d.backgroundImageDataUrl() != null && !d.backgroundImageDataUrl().isBlank()) {
            int comma = d.backgroundImageDataUrl().indexOf(',');
            if (comma > 0) {
                String base64 = d.backgroundImageDataUrl().substring(comma + 1).trim();
                if (!base64.isEmpty()) {
                    out.append(embeddedPngRectXml(nextId.apply("cvr"), nextId.apply("cvr"),
                            PAGE_TX, PAGE_TY, PAGE_W, PAGE_H, base64));
                }
            }
        }
        if (d.layoutElements() != null) {
            for (CoverPageItem.PositionedTextElement el : d.layoutElements()) {
                if (el.text() == null || el.text().isBlank()) {
                    continue;
                }
                double srcW = el.pageWidth() > 0 ? el.pageWidth() : PAGE_W;
                double srcH = el.pageHeight() > 0 ? el.pageHeight() : PAGE_H;
                double sx = PAGE_W / srcW;
                double sy = PAGE_H / srcH;
                double x = PAGE_TX + el.x() * sx;
                double y = PAGE_TY + el.y() * sy;
                double w = Math.max(24.0, el.w() * sx + 8.0);
                double h = Math.max(12.0, el.h() * sy + 4.0);
                double fs = Math.max(6.0, Math.min(48.0, (el.fontSize() > 0 ? el.fontSize() : 10.0) * Math.min(sx, sy)));
                double leading = Math.max(fs + 2.0, fs * 1.24);
                String align = switch (el.align() == null ? "left" : el.align().toLowerCase()) {
                    case "center" -> "CenterAlign";
                    case "right" -> "RightAlign";
                    default -> "LeftAlign";
                };
                String font = CoverPageFileImporter.containsDevanagari(el.text()) ? FONT_HI : FONT_EN;
                String fillColor = (el.color() != null && el.color().toLowerCase().contains("c81e1e"))
                        ? COLOR_RED : COLOR_BLACK;
                StringBuilder body = new StringBuilder();
                for (String line : el.text().split("\\r?\\n")) {
                    body.append(para(line, fs, el.bold(), align, fillColor, font, leading));
                }
                out.append(boxText(nextId, files, allStoryIds, x, y, w, h, body.toString()));
            }
        }
        return out.toString();
    }

    private static String embeddedPngRectXml(String rectId, String imageId,
                                             double x, double y, double w, double h, String base64Png) {
        String fw = IdmlTemplateGenerator.formatCoord(w);
        String fh = IdmlTemplateGenerator.formatCoord(h);
        return "\t\t<Rectangle Self=\"" + rectId + "\" ContentType=\"GraphicType\" ItemLayer=\"uba\" StrokeWeight=\"0\" StrokeColor=\"Swatch/None\" FillColor=\"Swatch/None\""
                + " ItemTransform=\"1 0 0 1 " + IdmlTemplateGenerator.formatCoord(x) + " " + IdmlTemplateGenerator.formatCoord(y) + "\">\n"
                + "\t\t\t<Properties>\n"
                + "\t\t\t\t<PathGeometry>\n"
                + "\t\t\t\t\t<GeometryPathType PathOpen=\"false\">\n"
                + "\t\t\t\t\t\t<PathPointArray>\n"
                + "\t\t\t\t\t\t\t<PathPointType Anchor=\"0 0\" LeftDirection=\"0 0\" RightDirection=\"0 0\" />\n"
                + "\t\t\t\t\t\t\t<PathPointType Anchor=\"0 " + fh + "\" LeftDirection=\"0 " + fh + "\" RightDirection=\"0 " + fh + "\" />\n"
                + "\t\t\t\t\t\t\t<PathPointType Anchor=\"" + fw + " " + fh + "\" LeftDirection=\"" + fw + " " + fh + "\" RightDirection=\"" + fw + " " + fh + "\" />\n"
                + "\t\t\t\t\t\t\t<PathPointType Anchor=\"" + fw + " 0\" LeftDirection=\"" + fw + " 0\" RightDirection=\"" + fw + " 0\" />\n"
                + "\t\t\t\t\t\t</PathPointArray>\n"
                + "\t\t\t\t\t</GeometryPathType>\n"
                + "\t\t\t\t</PathGeometry>\n"
                + "\t\t\t</Properties>\n"
                + "\t\t\t<Image Self=\"" + imageId + "\" ImageTypeName=\"$ID/Portable Network Graphics (PNG)\" ItemTransform=\"1 0 0 1 0 0\">\n"
                + "\t\t\t\t<Link Self=\"" + imageId + "lnk\" LinkResourceURI=\"file:cover-bg-" + rectId + ".png\" StoredState=\"Embedded\" />\n"
                + "\t\t\t\t<Contents><![CDATA[" + base64Png + "]]></Contents>\n"
                + "\t\t\t</Image>\n"
                + "\t\t</Rectangle>\n";
    }

    private static double appendOmrExampleBlock(StringBuilder out, Function<String, String> nextId,
                                                TreeMap<String, byte[]> files, List<String> allStoryIds,
                                                double x, double y, double width, String title,
                                                String questionLabel, String rowPrefix, boolean hindi, double scale) {
        String font = hindi ? FONT_HI : FONT_EN;
        if (title != null && !title.isBlank()) {
            out.append(boxText(nextId, files, allStoryIds, x, y, width, 16 * scale,
                    para(title, 9.0 * scale, true, "LeftAlign", COLOR_BLACK, font, 12.0 * scale)));
            y += 16.0 * scale;
        }
        out.append(boxText(nextId, files, allStoryIds, x, y, width, 14 * scale,
                para(questionLabel, 8.2 * scale, false, "LeftAlign", COLOR_BLACK, font, 11.0 * scale)));
        y += 15.0 * scale;

        String[] letters = {"A", "B", "C", "D"};
        int[] filledCol = {1, 2, 1};
        double startBubblesX = x + 52.0;
        double gapX = Math.min(34.0, (width - 60.0) / 4.0);
        double diameter = 14.0 * scale;

        for (int r = 0; r < 3; r++) {
            out.append(boxText(nextId, files, allStoryIds, x + 2, y + 1, 46, 15 * scale,
                    para(rowPrefix + (r + 1), 8.2 * scale, false, "LeftAlign", COLOR_BLACK, font, 11.0 * scale)));
            for (int c = 0; c < 4; c++) {
                double bx = startBubblesX + c * gapX;
                boolean filled = (c == filledCol[r]);
                out.append(ovalXml(nextId.apply("cvr"), bx, y, diameter, diameter,
                        0.75, COLOR_BLACK, filled ? COLOR_BLACK : "Swatch/None"));
                out.append(boxText(nextId, files, allStoryIds, bx, y + 2.5 * scale, diameter, 10 * scale,
                        para(letters[c], 7.0 * scale, true, "CenterAlign", filled ? "Color/Paper" : COLOR_BLACK, FONT_EN, 8.5 * scale)));
            }
            y += 20.0 * scale;
        }
        return y + 6.0 * scale;
    }

    private static double appendInstructionsSection(StringBuilder out, boolean bilingual,
                                                    String titleEn, String titleHi,
                                                    List<CoverPageDesign.InstructionItem> items,
                                                    Function<String, String> nextId,
                                                    TreeMap<String, byte[]> files,
                                                    List<String> allStoryIds,
                                                    double left, double y,
                                                    double fontSize, double leading, double scale) {
        if ((titleEn != null && !titleEn.isBlank()) || (bilingual && titleHi != null && !titleHi.isBlank())) {
            if (bilingual) {
                out.append(boxText(nextId, files, allStoryIds, left, y, HALF_W, 18 * scale,
                        para(titleEn, fontSize + 0.5, true, "LeftAlign", COLOR_BLACK, FONT_EN, leading)));
                out.append(boxText(nextId, files, allStoryIds, left + HALF_W + COL_GAP, y, HALF_W, 18 * scale,
                        para(titleHi, fontSize + 0.8, true, "LeftAlign", COLOR_BLACK, FONT_HI, leading)));
            } else {
                out.append(boxText(nextId, files, allStoryIds, left, y, COVER_W, 18 * scale,
                        para(titleEn, fontSize + 0.5, true, "LeftAlign", COLOR_BLACK, FONT_EN, leading)));
            }
            y += 20.0 * scale;
        }
        if (items == null || items.isEmpty()) {
            return y;
        }
        for (CoverPageDesign.InstructionItem item : items) {
            String prefix = (item.number() == null || item.number().isBlank()) ? "" : item.number().trim() + ". ";
            String enText = prefix + (item.en() == null ? "" : item.en().trim());
            if (bilingual) {
                String hiText = prefix + (item.hi() == null ? "" : item.hi().trim());
                double hEn = estimateBoxHeight(enText, HALF_W, fontSize, leading);
                double hHi = estimateBoxHeight(hiText, HALF_W, fontSize + 0.3, leading);
                double rowH = Math.max(hEn, hHi);
                out.append(boxText(nextId, files, allStoryIds, left, y, HALF_W, rowH,
                        para(enText, fontSize, false, "LeftJustified", COLOR_BLACK, FONT_EN, leading)));
                out.append(boxText(nextId, files, allStoryIds, left + HALF_W + COL_GAP, y, HALF_W, rowH,
                        para(hiText, fontSize + 0.3, false, "LeftJustified", COLOR_BLACK, FONT_HI, leading)));
                y += rowH + 6.0 * scale;
            } else {
                double rowH = estimateBoxHeight(enText, COVER_W, fontSize, leading);
                out.append(boxText(nextId, files, allStoryIds, left, y, COVER_W, rowH,
                        para(enText, fontSize, false, "LeftJustified", COLOR_BLACK, FONT_EN, leading)));
                y += rowH + 6.0 * scale;
            }
        }
        return y;
    }

    private static double appendCustomBlocks(StringBuilder out, List<CoverPageDesign.CustomTextBlock> blocks,
                                             Function<String, String> nextId, TreeMap<String, byte[]> files,
                                             List<String> allStoryIds, double left, double y, double width, double scale) {
        if (blocks == null || blocks.isEmpty()) {
            return y;
        }
        for (CoverPageDesign.CustomTextBlock block : blocks) {
            if (block.text() == null || block.text().isBlank()) {
                continue;
            }
            double fs = (block.fontSize() > 0 ? Math.min(28.0, Math.max(7.0, block.fontSize())) : 10.0) * scale;
            double leading = Math.max(fs + 3.0 * scale, fs * 1.3);
            String align = switch (block.align() == null ? "left" : block.align().toLowerCase()) {
                case "center" -> "CenterAlign";
                case "right" -> "RightAlign";
                default -> "LeftAlign";
            };
            StringBuilder body = new StringBuilder();
            for (String line : block.text().split("\\r?\\n")) {
                body.append(para(line, fs, block.bold(), align, COLOR_BLACK, FONT_EN, leading));
            }
            double h = estimateBoxHeight(block.text(), width, fs, leading);
            out.append(boxText(nextId, files, allStoryIds, left, y, width, h, body.toString()));
            y += h + 6.0 * scale;
        }
        return y;
    }

    private static double estimateBoxHeight(String text, double widthPt, double fontSize, double leading) {
        if (text == null || text.isBlank()) {
            return leading;
        }
        double avgCharWidth = Math.max(2.5, fontSize * 0.48);
        int charsPerLine = Math.max(12, (int) Math.floor(widthPt / avgCharWidth));
        int totalLines = 0;
        for (String line : text.split("\\r?\\n")) {
            totalLines += Math.max(1, (int) Math.ceil((double) line.length() / charsPerLine));
        }
        return Math.max(leading, totalLines * leading + 2.0);
    }

    private static String boxText(Function<String, String> nextId, TreeMap<String, byte[]> files,
                                  List<String> allStoryIds, double x, double y, double w, double h,
                                  String paragraphsXml) {
        String storyId = nextId.apply("cvr");
        String storyXml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<idPkg:Story xmlns:idPkg=\"http://ns.adobe.com/AdobeInDesign/idml/1.0/packaging\" DOMVersion=\"21.4\">\n"
                + "\t<Story Self=\"" + storyId + "\" AppliedTOCStyle=\"n\" UserText=\"true\" IsEndnoteStory=\"false\" TrackChanges=\"false\" StoryTitle=\"$ID/\" AppliedNamedGrid=\"n\">\n"
                + "\t\t<StoryPreference OpticalMarginAlignment=\"false\" OpticalMarginSize=\"12\" FrameType=\"TextFrameType\" StoryOrientation=\"Horizontal\" StoryDirection=\"LeftToRightDirection\" />\n"
                + "\t\t<InCopyExportOption IncludeGraphicProxies=\"true\" IncludeAllResources=\"false\" />\n"
                + paragraphsXml
                + "\t</Story>\n"
                + "</idPkg:Story>\n";
        files.put("Stories/Story_" + storyId + ".xml", storyXml.getBytes(StandardCharsets.UTF_8));
        allStoryIds.add(storyId);
        return IdmlTemplateGenerator.textFrameXml(nextId.apply("cvr"), storyId, x, y, w, h);
    }

    private static String para(String text, double pointSize, boolean bold, String justification,
                               String fillColor, String fontFamily, double leading) {
        String safe = IdmlTemplateGenerator.escape(text == null ? "" : text).replace('\t', ' ');
        String style = bold ? "Bold" : "Regular";
        return "\t\t<ParagraphStyleRange AppliedParagraphStyle=\"ParagraphStyle/$ID/NormalParagraphStyle\" Justification=\"" + justification + "\">\n"
                + "\t\t\t<Properties>\n"
                + "\t\t\t\t<Leading type=\"unit\">" + IdmlTemplateGenerator.formatPoints(leading) + "</Leading>\n"
                + "\t\t\t</Properties>\n"
                + "\t\t\t<CharacterStyleRange AppliedCharacterStyle=\"CharacterStyle/$ID/[No character style]\" FontStyle=\"" + style
                + "\" PointSize=\"" + IdmlTemplateGenerator.formatPoints(pointSize) + "\" FillColor=\"" + fillColor + "\">\n"
                + "\t\t\t\t<Properties>\n"
                + "\t\t\t\t\t<AppliedFont type=\"string\">" + IdmlTemplateGenerator.escape(fontFamily) + "</AppliedFont>\n"
                + "\t\t\t\t</Properties>\n"
                + "\t\t\t\t<Content>" + safe + "</Content>\n"
                + "\t\t\t</CharacterStyleRange>\n"
                + "\t\t</ParagraphStyleRange>\n";
    }

    private static String qrPlaceholderXml(Function<String, String> nextId, double x, double y, double size) {
        double u = size / 26.0;
        StringBuilder sb = new StringBuilder();
        sb.append(rectXml(nextId.apply("cvr"), x, y, size, size, 1.0, COLOR_BLACK, "Color/Paper"));
        double[][] finders = {{2, 2}, {17, 2}, {2, 17}};
        for (double[] f : finders) {
            sb.append(rectXml(nextId.apply("cvr"), x + f[0] * u, y + f[1] * u, 7 * u, 7 * u, 1.2, COLOR_BLACK, "Swatch/None"));
            sb.append(rectXml(nextId.apply("cvr"), x + (f[0] + 2) * u, y + (f[1] + 2) * u, 3 * u, 3 * u, 0.0, "Swatch/None", COLOR_BLACK));
        }
        double[][] dots = {
                {11, 3}, {13, 6}, {11, 10}, {14, 11}, {19, 11}, {4, 12},
                {8, 12}, {12, 15}, {16, 15}, {21, 15}, {11, 19}, {15, 19}, {18, 21}, {22, 20}
        };
        for (double[] pt : dots) {
            sb.append(rectXml(nextId.apply("cvr"), x + pt[0] * u, y + pt[1] * u, 2 * u, 2 * u, 0.0, "Swatch/None", COLOR_BLACK));
        }
        return sb.toString();
    }

    private static String watermarkXml(Function<String, String> nextId, TreeMap<String, byte[]> files,
                                       List<String> allStoryIds, String text, double x, double y) {
        String storyId = nextId.apply("cvr");
        String paragraphs = "\t\t<ParagraphStyleRange AppliedParagraphStyle=\"ParagraphStyle/$ID/NormalParagraphStyle\" Justification=\"CenterAlign\">\n"
                + "\t\t\t<CharacterStyleRange AppliedCharacterStyle=\"CharacterStyle/$ID/[No character style]\" FontStyle=\"Bold\" PointSize=\"24\" FillColor=\"" + COLOR_BLACK + "\" FillTint=\"12\">\n"
                + "\t\t\t\t<Properties><AppliedFont type=\"string\">" + IdmlTemplateGenerator.escape(FONT_EN) + "</AppliedFont></Properties>\n"
                + "\t\t\t\t<Content>" + IdmlTemplateGenerator.escape(text) + "</Content>\n"
                + "\t\t\t</CharacterStyleRange>\n"
                + "\t\t</ParagraphStyleRange>\n";
        String storyXml = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
                + "<idPkg:Story xmlns:idPkg=\"http://ns.adobe.com/AdobeInDesign/idml/1.0/packaging\" DOMVersion=\"21.4\">\n"
                + "\t<Story Self=\"" + storyId + "\" AppliedTOCStyle=\"n\" UserText=\"true\" IsEndnoteStory=\"false\" TrackChanges=\"false\" StoryTitle=\"$ID/\" AppliedNamedGrid=\"n\">\n"
                + "\t\t<StoryPreference OpticalMarginAlignment=\"false\" OpticalMarginSize=\"12\" FrameType=\"TextFrameType\" StoryOrientation=\"Horizontal\" StoryDirection=\"LeftToRightDirection\" />\n"
                + "\t\t<InCopyExportOption IncludeGraphicProxies=\"true\" IncludeAllResources=\"false\" />\n"
                + paragraphs
                + "\t</Story>\n"
                + "</idPkg:Story>\n";
        files.put("Stories/Story_" + storyId + ".xml", storyXml.getBytes(StandardCharsets.UTF_8));
        allStoryIds.add(storyId);
        String frameId = nextId.apply("cvr");
        String frame = IdmlTemplateGenerator.textFrameXml(frameId, storyId, x, y, 160, 32);
        return frame.replaceFirst("ItemTransform=\"1 0 0 1 ", "ItemTransform=\"0 -1 1 0 ");
    }

    private static String rectXml(String id, double x, double y, double w, double h,
                                  double strokeWeight, String strokeColor, String fillColor) {
        String fw = IdmlTemplateGenerator.formatCoord(w);
        String fh = IdmlTemplateGenerator.formatCoord(h);
        return "\t\t<Rectangle Self=\"" + id + "\" ContentType=\"Unassigned\" ItemLayer=\"uba\" StrokeWeight=\"" + IdmlTemplateGenerator.formatPoints(strokeWeight)
                + "\" StrokeColor=\"" + strokeColor + "\" FillColor=\"" + fillColor
                + "\" ItemTransform=\"1 0 0 1 " + IdmlTemplateGenerator.formatCoord(x) + " " + IdmlTemplateGenerator.formatCoord(y) + "\">\n"
                + "\t\t\t<Properties>\n"
                + "\t\t\t\t<PathGeometry>\n"
                + "\t\t\t\t\t<GeometryPathType PathOpen=\"false\">\n"
                + "\t\t\t\t\t\t<PathPointArray>\n"
                + "\t\t\t\t\t\t\t<PathPointType Anchor=\"0 0\" LeftDirection=\"0 0\" RightDirection=\"0 0\" />\n"
                + "\t\t\t\t\t\t\t<PathPointType Anchor=\"0 " + fh + "\" LeftDirection=\"0 " + fh + "\" RightDirection=\"0 " + fh + "\" />\n"
                + "\t\t\t\t\t\t\t<PathPointType Anchor=\"" + fw + " " + fh + "\" LeftDirection=\"" + fw + " " + fh + "\" RightDirection=\"" + fw + " " + fh + "\" />\n"
                + "\t\t\t\t\t\t\t<PathPointType Anchor=\"" + fw + " 0\" LeftDirection=\"" + fw + " 0\" RightDirection=\"" + fw + " 0\" />\n"
                + "\t\t\t\t\t\t</PathPointArray>\n"
                + "\t\t\t\t\t</GeometryPathType>\n"
                + "\t\t\t\t</PathGeometry>\n"
                + "\t\t\t</Properties>\n"
                + "\t\t</Rectangle>\n";
    }

    private static String lineXml(String id, double x1, double y1, double x2, double y2,
                                  double strokeWeight, String strokeColor) {
        return "\t\t<GraphicLine Self=\"" + id + "\" ItemLayer=\"uba\" StrokeWeight=\"" + IdmlTemplateGenerator.formatPoints(strokeWeight)
                + "\" StrokeColor=\"" + strokeColor + "\" ItemTransform=\"1 0 0 1 0 0\">\n"
                + "\t\t\t<Properties>\n"
                + "\t\t\t\t<PathGeometry>\n"
                + "\t\t\t\t\t<GeometryPathType PathOpen=\"true\">\n"
                + "\t\t\t\t\t\t<PathPointArray>\n"
                + "\t\t\t\t\t\t\t<PathPointType Anchor=\"" + IdmlTemplateGenerator.formatCoord(x1) + " " + IdmlTemplateGenerator.formatCoord(y1) + "\" LeftDirection=\"" + IdmlTemplateGenerator.formatCoord(x1) + " " + IdmlTemplateGenerator.formatCoord(y1) + "\" RightDirection=\"" + IdmlTemplateGenerator.formatCoord(x1) + " " + IdmlTemplateGenerator.formatCoord(y1) + "\" />\n"
                + "\t\t\t\t\t\t\t<PathPointType Anchor=\"" + IdmlTemplateGenerator.formatCoord(x2) + " " + IdmlTemplateGenerator.formatCoord(y2) + "\" LeftDirection=\"" + IdmlTemplateGenerator.formatCoord(x2) + " " + IdmlTemplateGenerator.formatCoord(y2) + "\" RightDirection=\"" + IdmlTemplateGenerator.formatCoord(x2) + " " + IdmlTemplateGenerator.formatCoord(y2) + "\" />\n"
                + "\t\t\t\t\t\t</PathPointArray>\n"
                + "\t\t\t\t\t</GeometryPathType>\n"
                + "\t\t\t\t</PathGeometry>\n"
                + "\t\t\t</Properties>\n"
                + "\t\t</GraphicLine>\n";
    }

    private static String ovalXml(String id, double x, double y, double w, double h,
                                  double strokeWeight, String strokeColor, String fillColor) {
        double rx = w / 2.0;
        double ry = h / 2.0;
        double kx = rx * 0.5522847498;
        double ky = ry * 0.5522847498;
        String cx = IdmlTemplateGenerator.formatCoord(rx);
        String cy = IdmlTemplateGenerator.formatCoord(ry);
        String fw = IdmlTemplateGenerator.formatCoord(w);
        String fh = IdmlTemplateGenerator.formatCoord(h);
        return "\t\t<Oval Self=\"" + id + "\" ContentType=\"Unassigned\" ItemLayer=\"uba\" StrokeWeight=\"" + IdmlTemplateGenerator.formatPoints(strokeWeight)
                + "\" StrokeColor=\"" + strokeColor + "\" FillColor=\"" + fillColor
                + "\" ItemTransform=\"1 0 0 1 " + IdmlTemplateGenerator.formatCoord(x) + " " + IdmlTemplateGenerator.formatCoord(y) + "\">\n"
                + "\t\t\t<Properties>\n"
                + "\t\t\t\t<PathGeometry>\n"
                + "\t\t\t\t\t<GeometryPathType PathOpen=\"false\">\n"
                + "\t\t\t\t\t\t<PathPointArray>\n"
                + "\t\t\t\t\t\t\t<PathPointType Anchor=\"" + cx + " 0\" LeftDirection=\"" + IdmlTemplateGenerator.formatCoord(rx - kx) + " 0\" RightDirection=\"" + IdmlTemplateGenerator.formatCoord(rx + kx) + " 0\" />\n"
                + "\t\t\t\t\t\t\t<PathPointType Anchor=\"" + fw + " " + cy + "\" LeftDirection=\"" + fw + " " + IdmlTemplateGenerator.formatCoord(ry - ky) + "\" RightDirection=\"" + fw + " " + IdmlTemplateGenerator.formatCoord(ry + ky) + "\" />\n"
                + "\t\t\t\t\t\t\t<PathPointType Anchor=\"" + cx + " " + fh + "\" LeftDirection=\"" + IdmlTemplateGenerator.formatCoord(rx + kx) + " " + fh + "\" RightDirection=\"" + IdmlTemplateGenerator.formatCoord(rx - kx) + " " + fh + "\" />\n"
                + "\t\t\t\t\t\t\t<PathPointType Anchor=\"0 " + cy + "\" LeftDirection=\"0 " + IdmlTemplateGenerator.formatCoord(ry + ky) + "\" RightDirection=\"0 " + IdmlTemplateGenerator.formatCoord(ry - ky) + "\" />\n"
                + "\t\t\t\t\t\t</PathPointArray>\n"
                + "\t\t\t\t\t</GeometryPathType>\n"
                + "\t\t\t\t</PathGeometry>\n"
                + "\t\t\t</Properties>\n"
                + "\t\t</Oval>\n";
    }
}
