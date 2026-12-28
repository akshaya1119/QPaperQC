package com.qpaperqc.backend.application.idml;

import java.util.ArrayList;
import java.util.List;

/**
 * One independent, individually customizable cover page (Front Cover 1, Front Cover 2,
 * Back Cover 1, Back Cover 2, etc.) inside a multi-page {@link CoverPageDesign}.
 *
 * <p>Supports both the structured booklet form mode (with optional reorderable {@code headerLines}
 * labeled A, B, C, D…) and <b>Exact Layout Mode</b> (when imported from a PDF/IDML):
 * {@code backgroundImageDataUrl} holds the crisp text-free page backdrop and {@code layoutElements}
 * holds every editable text block at its exact coordinates in page points.
 */
public record CoverPageItem(
        String id,
        String label,
        String kind, // "FRONT_COVER" | "BACK_COVER" | "INSTRUCTIONS" | "BLANK" | "CUSTOM" | "EXACT_LAYOUT"
        boolean showQrCode,
        boolean showWatermark,
        boolean showHeader,
        boolean showCandidateBox,
        boolean showOmrExample,
        String paperCode,
        String bookletNumberLabel,
        String bookletNumber,
        String examTitle,
        String courseTitle,
        String subjectSubtitle,
        String seriesLabel,
        String timeEn,
        String timeHi,
        String maxMarksEn,
        String maxMarksHi,
        String invigilatorLabelEn,
        String invigilatorLabelHi,
        String candidateHeadingEn,
        String candidateHeadingHi,
        List<CoverPageDesign.CandidateFieldItem> candidateFields,
        String instructionsTitleEn,
        String instructionsTitleHi,
        List<CoverPageDesign.InstructionItem> instructionsBeforeExample,
        String omrExampleTitleEn,
        String omrExampleTitleHi,
        String omrExampleNoteEn,
        String omrExampleNoteHi,
        List<CoverPageDesign.InstructionItem> instructionsAfterExample,
        String footerNoteEn,
        String footerNoteHi,
        List<CoverPageDesign.CustomTextBlock> customBlocks,
        String backgroundNote,
        String backgroundImageDataUrl,
        List<PositionedTextElement> layoutElements,
        List<HeaderLineItem> headerLines
) {

    public static final String KIND_FRONT_COVER = "FRONT_COVER";
    public static final String KIND_BACK_COVER = "BACK_COVER";
    public static final String KIND_INSTRUCTIONS = "INSTRUCTIONS";
    public static final String KIND_BLANK = "BLANK";
    public static final String KIND_CUSTOM = "CUSTOM";
    public static final String KIND_EXACT_LAYOUT = "EXACT_LAYOUT";

    /** Reorderable paper header detail line (A, B, C, D…) displayed in the cover header block. */
    public record HeaderLineItem(
            String id,
            String key,
            String label,
            String text,
            double fontSize,
            boolean bold,
            String align
    ) {
    }

    /** Single editable text box positioned on a cover page (coordinates in PDF points, top-left origin). */
    public record PositionedTextElement(
            String id,
            double x,
            double y,
            double w,
            double h,
            double pageWidth,
            double pageHeight,
            String text,
            double fontSize,
            boolean bold,
            boolean italic,
            String align,
            String color,
            double rotation
    ) {
    }

    /** Backward-compatible 36-arg constructor predating exact-layout & reorderable header fields. */
    public CoverPageItem(
            String id,
            String label,
            String kind,
            boolean showQrCode,
            boolean showWatermark,
            boolean showHeader,
            boolean showCandidateBox,
            boolean showOmrExample,
            String paperCode,
            String bookletNumberLabel,
            String bookletNumber,
            String examTitle,
            String courseTitle,
            String subjectSubtitle,
            String seriesLabel,
            String timeEn,
            String timeHi,
            String maxMarksEn,
            String maxMarksHi,
            String invigilatorLabelEn,
            String invigilatorLabelHi,
            String candidateHeadingEn,
            String candidateHeadingHi,
            List<CoverPageDesign.CandidateFieldItem> candidateFields,
            String instructionsTitleEn,
            String instructionsTitleHi,
            List<CoverPageDesign.InstructionItem> instructionsBeforeExample,
            String omrExampleTitleEn,
            String omrExampleTitleHi,
            String omrExampleNoteEn,
            String omrExampleNoteHi,
            List<CoverPageDesign.InstructionItem> instructionsAfterExample,
            String footerNoteEn,
            String footerNoteHi,
            List<CoverPageDesign.CustomTextBlock> customBlocks,
            String backgroundNote
    ) {
        this(
                id, label, kind, showQrCode, showWatermark, showHeader, showCandidateBox, showOmrExample,
                paperCode, bookletNumberLabel, bookletNumber, examTitle, courseTitle, subjectSubtitle,
                seriesLabel, timeEn, timeHi, maxMarksEn, maxMarksHi, invigilatorLabelEn, invigilatorLabelHi,
                candidateHeadingEn, candidateHeadingHi, candidateFields, instructionsTitleEn, instructionsTitleHi,
                instructionsBeforeExample, omrExampleTitleEn, omrExampleTitleHi, omrExampleNoteEn, omrExampleNoteHi,
                instructionsAfterExample, footerNoteEn, footerNoteHi, customBlocks, backgroundNote,
                null, List.of(), List.of()
        );
    }

    /** Backward-compatible 38-arg constructor predating reorderable headerLines. */
    public CoverPageItem(
            String id,
            String label,
            String kind,
            boolean showQrCode,
            boolean showWatermark,
            boolean showHeader,
            boolean showCandidateBox,
            boolean showOmrExample,
            String paperCode,
            String bookletNumberLabel,
            String bookletNumber,
            String examTitle,
            String courseTitle,
            String subjectSubtitle,
            String seriesLabel,
            String timeEn,
            String timeHi,
            String maxMarksEn,
            String maxMarksHi,
            String invigilatorLabelEn,
            String invigilatorLabelHi,
            String candidateHeadingEn,
            String candidateHeadingHi,
            List<CoverPageDesign.CandidateFieldItem> candidateFields,
            String instructionsTitleEn,
            String instructionsTitleHi,
            List<CoverPageDesign.InstructionItem> instructionsBeforeExample,
            String omrExampleTitleEn,
            String omrExampleTitleHi,
            String omrExampleNoteEn,
            String omrExampleNoteHi,
            List<CoverPageDesign.InstructionItem> instructionsAfterExample,
            String footerNoteEn,
            String footerNoteHi,
            List<CoverPageDesign.CustomTextBlock> customBlocks,
            String backgroundNote,
            String backgroundImageDataUrl,
            List<PositionedTextElement> layoutElements
    ) {
        this(
                id, label, kind, showQrCode, showWatermark, showHeader, showCandidateBox, showOmrExample,
                paperCode, bookletNumberLabel, bookletNumber, examTitle, courseTitle, subjectSubtitle,
                seriesLabel, timeEn, timeHi, maxMarksEn, maxMarksHi, invigilatorLabelEn, invigilatorLabelHi,
                candidateHeadingEn, candidateHeadingHi, candidateFields, instructionsTitleEn, instructionsTitleHi,
                instructionsBeforeExample, omrExampleTitleEn, omrExampleTitleHi, omrExampleNoteEn, omrExampleNoteHi,
                instructionsAfterExample, footerNoteEn, footerNoteHi, customBlocks, backgroundNote,
                backgroundImageDataUrl, layoutElements, List.of()
        );
    }

    public boolean isExactLayout() {
        return KIND_EXACT_LAYOUT.equalsIgnoreCase(kind)
                || (backgroundImageDataUrl != null && !backgroundImageDataUrl.isBlank())
                || (layoutElements != null && !layoutElements.isEmpty());
    }

    public CoverPageItem normalized(String fallbackId, String fallbackLabel, String fallbackKind) {
        String resolvedKind = (kind == null || kind.isBlank()) ? fallbackKind : kind.trim().toUpperCase();
        return new CoverPageItem(
                (id == null || id.isBlank()) ? fallbackId : id.trim(),
                (label == null || label.isBlank()) ? fallbackLabel : label.trim(),
                resolvedKind,
                showQrCode,
                showWatermark,
                showHeader,
                showCandidateBox,
                showOmrExample,
                nz(paperCode),
                nz(bookletNumberLabel),
                nz(bookletNumber),
                nz(examTitle),
                nz(courseTitle),
                nz(subjectSubtitle),
                nz(seriesLabel),
                nz(timeEn),
                nz(timeHi),
                nz(maxMarksEn),
                nz(maxMarksHi),
                nz(invigilatorLabelEn),
                nz(invigilatorLabelHi),
                nz(candidateHeadingEn),
                nz(candidateHeadingHi),
                candidateFields == null ? List.of() : new ArrayList<>(candidateFields),
                nz(instructionsTitleEn),
                nz(instructionsTitleHi),
                instructionsBeforeExample == null ? List.of() : new ArrayList<>(instructionsBeforeExample),
                nz(omrExampleTitleEn),
                nz(omrExampleTitleHi),
                nz(omrExampleNoteEn),
                nz(omrExampleNoteHi),
                instructionsAfterExample == null ? List.of() : new ArrayList<>(instructionsAfterExample),
                nz(footerNoteEn),
                nz(footerNoteHi),
                customBlocks == null ? List.of() : new ArrayList<>(customBlocks),
                nz(backgroundNote),
                backgroundImageDataUrl == null || backgroundImageDataUrl.isBlank() ? null : backgroundImageDataUrl,
                layoutElements == null ? List.of() : new ArrayList<>(layoutElements),
                headerLines == null ? List.of() : new ArrayList<>(headerLines)
        );
    }

    public static CoverPageItem exactLayoutPage(String id, String label, String backgroundImageDataUrl,
                                                List<PositionedTextElement> elements) {
        return new CoverPageItem(
                id, label, KIND_EXACT_LAYOUT,
                false, false, false, false, false,
                "", "", "", "", "", "", "",
                "", "", "", "", "", "", "", "",
                List.of(), "", "", List.of(),
                "", "", "", "", List.of(),
                "", "", List.of(), "",
                backgroundImageDataUrl,
                elements == null ? List.of() : new ArrayList<>(elements),
                List.of()
        );
    }

    public static CoverPageItem fromFrontLegacy(CoverPageDesign d, String id, String label) {
        return new CoverPageItem(
                id, label, KIND_FRONT_COVER,
                d.showQrCode(), d.showWatermark(), true, true, false,
                nz(d.paperCode()), nz(d.bookletNumberLabel()), nz(d.bookletNumber()),
                nz(d.examTitle()), nz(d.courseTitle()), nz(d.subjectSubtitle()), nz(d.seriesLabel()),
                nz(d.timeEn()), nz(d.timeHi()), nz(d.maxMarksEn()), nz(d.maxMarksHi()),
                nz(d.invigilatorLabelEn()), nz(d.invigilatorLabelHi()),
                nz(d.candidateHeadingEn()), nz(d.candidateHeadingHi()),
                d.candidateFields() == null ? List.of() : d.candidateFields(),
                nz(d.frontInstructionsTitleEn()), nz(d.frontInstructionsTitleHi()),
                d.frontInstructions() == null ? List.of() : d.frontInstructions(),
                "", "", "", "", List.of(),
                nz(d.frontFooterNoteEn()), nz(d.frontFooterNoteHi()),
                d.frontCustomBlocks() == null ? List.of() : d.frontCustomBlocks(),
                "", null, List.of(), List.of()
        );
    }

    public static CoverPageItem fromBackLegacy(CoverPageDesign d, String id, String label) {
        return new CoverPageItem(
                id, label, KIND_BACK_COVER,
                d.backShowQrCode(), d.showWatermark(), false, false, d.showOmrExample(),
                nz(d.paperCode()), nz(d.bookletNumberLabel()), nz(d.bookletNumber()),
                nz(d.examTitle()), nz(d.courseTitle()), nz(d.subjectSubtitle()), nz(d.seriesLabel()),
                "", "", "", "", "", "", "", "",
                List.of(),
                nz(d.backInstructionsTitleEn()), nz(d.backInstructionsTitleHi()),
                d.backInstructionsBeforeExample() == null ? List.of() : d.backInstructionsBeforeExample(),
                nz(d.omrExampleTitleEn()), nz(d.omrExampleTitleHi()),
                nz(d.omrExampleNoteEn()), nz(d.omrExampleNoteHi()),
                d.backInstructionsAfterExample() == null ? List.of() : d.backInstructionsAfterExample(),
                "", "",
                d.backCustomBlocks() == null ? List.of() : d.backCustomBlocks(),
                "", null, List.of(), List.of()
        );
    }

    public static CoverPageItem blankPage(String id, String label, String backgroundNote) {
        return new CoverPageItem(
                id, label, KIND_BLANK,
                false, false, false, false, false,
                "", "", "", "", "", "", "",
                "", "", "", "", "", "", "", "",
                List.of(), "", "", List.of(),
                "", "", "", "", List.of(),
                "", "", List.of(), nz(backgroundNote),
                null, List.of(), List.of()
        );
    }

    public boolean isEffectivelyBlank() {
        if (isExactLayout()) {
            return false;
        }
        boolean hasText = !instructionsTitleEn.isBlank() || !instructionsTitleHi.isBlank()
                || !instructionsBeforeExample.isEmpty() || !instructionsAfterExample.isEmpty()
                || !customBlocks.isEmpty() || !footerNoteEn.isBlank() || !footerNoteHi.isBlank();
        return KIND_BLANK.equalsIgnoreCase(kind) && !hasText && !showHeader && !showCandidateBox && !showOmrExample && !showQrCode;
    }

    private static String nz(String v) {
        return v == null ? "" : v;
    }
}
