package com.qpaperqc.backend.application.idml;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Parses an existing booklet cover page design from a PDF (via Apache PDFBox) or an IDML package
 * (both QPaperQC-generated cover IDMLs and general InDesign IDMLs) into an editable
 * {@link CoverPageDesign} so users can modify every field in the Cover Page Designer UI.
 */
@Component
public class CoverPageFileImporter {

    public enum ImportTarget {
        AUTO,
        FRONT,
        BACK,
        BOTH,
        FRONT_ONLY,
        BACK_ONLY,
        FRONT_THEN_BACK,
        BACK_THEN_FRONT;

        public static ImportTarget parse(String raw) {
            if (raw == null || raw.isBlank()) {
                return AUTO;
            }
            return switch (raw.trim().toUpperCase(Locale.ROOT).replace('-', '_')) {
                case "FRONT" -> FRONT;
                case "BACK" -> BACK;
                case "BOTH" -> BOTH;
                case "FRONT_ONLY" -> FRONT_ONLY;
                case "BACK_ONLY" -> BACK_ONLY;
                case "FRONT_THEN_BACK", "FRONT_BACK" -> FRONT_THEN_BACK;
                case "BACK_THEN_FRONT", "BACK_FRONT", "SPREAD" -> BACK_THEN_FRONT;
                default -> AUTO;
            };
        }
    }

    public record ImportResult(
            CoverPageDesign design,
            boolean includeFrontCover,
            boolean includeBackCover,
            String sourceType,
            int pageCount,
            boolean detectedBilingual,
            int frontFieldsExtracted,
            int backFieldsExtracted,
            List<String> warnings
    ) {
    }

    /** Intermediate geometry-aware text segment extracted from either PDF or IDML. */
    record Segment(
            double x,
            double y,
            double w,
            double h,
            String text,
            double fontSize,
            boolean bold,
            String align,
            boolean red,
            boolean watermarkLike,
            int sourceOrder
    ) {
        double centerX() {
            return x + w / 2.0;
        }

        boolean hasDevanagari() {
            return containsDevanagari(text);
        }
    }

    record ExtractedPage(
            int pageIndex,
            double width,
            double height,
            List<Segment> segments,
            boolean hasQrLikeGraphic,
            boolean hasOmrBubbles
    ) {
    }

    private static final Pattern NUMBERED_ITEM = Pattern.compile(
            "^\\s*(?:\\((\\d{1,2})\\)|(\\d{1,2})[.)])\\s+(.*)$");
    private static final Pattern DIGITS_BOOKLET = Pattern.compile("\\b(\\d{4,12})\\b");
    private static final Pattern SINGLE_SERIES_LETTER = Pattern.compile("^[A-D]$");
    private static final Pattern PAPER_CODE_LABELED = Pattern.compile(
            "(?i)(?:paper\\s*code|subject\\s*code|catch\\s*(?:no\\.?|number|code)|course\\s*code|code)\\s*[:\\-]?\\s*([A-Za-z0-9][A-Za-z0-9\\-/]{2,18})");
    private static final Pattern TIME_EN = Pattern.compile("(?i)\\b(time|duration)\\b");
    private static final Pattern TIME_HI = Pattern.compile("समय");
    private static final Pattern MARKS_EN = Pattern.compile("(?i)\\b(max(?:imum)?\\s*marks|full\\s*marks|total\\s*marks|marks)\\b");
    private static final Pattern MARKS_HI = Pattern.compile("(अधिकतम\\s*अंक|पूर्णांक|कुल\\s*अंक)");
    private static final Pattern INVIGILATOR_EN = Pattern.compile("(?i)(signature.*invigilator|invigilator.*signature|\\binvigilator\\b)");
    private static final Pattern INVIGILATOR_HI = Pattern.compile("कक्ष\\s*निरीक्षक");
    private static final Pattern BOOKLET_NO_LABEL = Pattern.compile(
            "(?i)(question\\s+booklet\\s+(?:no\\.?|number)|booklet\\s+(?:no\\.?|number)|serial\\s+(?:no\\.?|number)|पुस्तिका\\s*(?:संख्या|क्रमांक))");
    private static final Pattern SERIES_LABEL = Pattern.compile(
            "(?i)(question\\s+booklet\\s+series|booklet\\s+series|test\\s+booklet\\s+series|\\bseries\\b|\\bset\\b|सीरीज|श्रृंखला|सेट)");
    private static final Pattern CANDIDATE_HEADING_EN = Pattern.compile(
            "(?i)(to\\s+be\\s+filled.*candidate|candidate.*fill|entries.*candidate|filled\\s+in\\s+by)");
    private static final Pattern CANDIDATE_HEADING_HI = Pattern.compile("(परीक्षार्थी\\s*स्वयं|निम्न\\s*पूर्तियाँ|अभ्यर्थी\\s*स्वयं)");
    private static final Pattern CANDIDATE_FIELD_HINT = Pattern.compile(
            "(?i)^(roll\\s*no\\.?|enrol+ment\\s*no\\.?|registration\\s*no\\.?|reg\\.?\\s*no\\.?|name\\s+of\\s+(?:the\\s+)?(?:exam\\s*)?cent(?:re|er)|exam\\s*cent(?:re|er)|cent(?:re|er)\\s*(?:name|code)|omr\\s*(?:answer[-\\s]*sheet|sheet)?\\s*no\\.?|candidate'?s?\\s*(?:name|signature)|signature\\s+of\\s+(?:the\\s+)?candidate|date\\s+of\\s+exam|college\\s*code|paper\\s*id)");
    private static final Pattern CANDIDATE_FIELD_HI_HINT = Pattern.compile(
            "^(अनुक्रमांक|नामांकन|पंजीकरण|परीक्षा\\s*केन्द्र|अभ्यर्थी\\s*का\\s*नाम|परीक्षार्थी\\s*के\\s*हस्ताक्षर|परीक्षा\\s*तिथि|उत्तर[-\\s]*पत्रक|केंद्र\\s*कोड)");
    private static final Pattern INSTRUCTIONS_TITLE_EN = Pattern.compile(
            "(?i)^(important\\s+|general\\s+)?instructions?(\\s+(to|for)\\s+(the\\s+)?(candidates?|examinees?))?\\s*[:\\-]?$");
    private static final Pattern INSTRUCTIONS_TITLE_HI = Pattern.compile(
            "^(?:(?:महत्वपूर्ण|सामान्य)\\s+)?(?:परीक्षार्थियों|अभ्यर्थियों)?\\s*(?:के\\s*लिए\\s*)?निर्देश\\s*[:\\-]?$");
    private static final Pattern FOOTER_NOTE_EN = Pattern.compile(
            "(?i)(remaining\\s+instructions|continued\\s+on|last\\s+page|turn\\s+over|\\bp\\.?\\s*t\\.?\\s*o\\.?\\b|next\\s+page|back\\s+page|see\\s+overleaf)");
    private static final Pattern FOOTER_NOTE_HI = Pattern.compile("(शेष\\s*निर्देश|अन्तिम\\s*पृष्ठ|अंतिम\\s*पृष्ठ|पिछले\\s*पृष्ठ)");
    private static final Pattern OMR_EXAMPLE_TITLE_EN = Pattern.compile("(?i)^(?:for\\s+)?example\\s*[:\\-]?$");
    private static final Pattern OMR_EXAMPLE_TITLE_HI = Pattern.compile("^उदाहरण\\s*[:\\-]?$");
    private static final Pattern OMR_QUESTION_SUB_EN = Pattern.compile("(?i)^question\\s*[:\\-]?$");
    private static final Pattern OMR_QUESTION_SUB_HI = Pattern.compile("^प्रश्न\\s*[:\\-]?$");
    private static final Pattern OMR_ROW_PATTERN = Pattern.compile("(?i)^(?:q\\.?\\s*\\d+|प्रश्न\\s*\\d+)\\s+[A-D]\\s+[A-D]\\s+[A-D]\\s+[A-D]$");
    private static final Pattern OMR_NOTE_EN = Pattern.compile("(?i)(illegible|over[-\\s]*writing|half\\s*filled|cancelled|cutting)");
    private static final Pattern OMR_NOTE_HI = Pattern.compile("(अपठित|ओवर[-\\s]*राइटिंग|आधा\\s*भरकर|निरस्त|काटा\\s*या\\s*बदला)");
    private static final Pattern UNDERLINE_ONLY = Pattern.compile("^[_\\-—–.·•\\s]{3,}$");
    private static final Pattern BUBBLE_ONLY = Pattern.compile("^(?:[A-D]\\s+){3}[A-D]$");
    private static final Pattern TRAILING_UNDERSCORES = Pattern.compile("[_\\-—–.]{3,}\\s*$");
    private static final Pattern CODE_TOKEN = Pattern.compile("^[A-Za-z0-9][A-Za-z0-9\\-/]{2,15}$");

    private static final Pattern XML_ATTR = Pattern.compile("([A-Za-z_:][A-Za-z0-9_.:-]*)\\s*=\\s*\"([^\"]*)\"");
    private static final Pattern SPREAD_REF = Pattern.compile("<idPkg:Spread\\s+src=\"([^\"]+)\"\\s*/>");
    private static final Pattern PAGE_TAG = Pattern.compile("<Page\\s+([^>]*)/?>");
    private static final Pattern TEXT_FRAME_BLOCK = Pattern.compile(
            "<TextFrame\\s+([^>]*)>(.*?)</TextFrame>", Pattern.DOTALL);
    private static final Pattern RECT_BLOCK = Pattern.compile("<Rectangle\\s+([^>]*)(?:/>|>.*?</Rectangle>)", Pattern.DOTALL);
    private static final Pattern OVAL_BLOCK = Pattern.compile("<Oval\\s+([^>]*)(?:/>|>.*?</Oval>)", Pattern.DOTALL);
    private static final Pattern PATH_POINT = Pattern.compile("Anchor=\"([\\d.-]+)\\s+([\\d.-]+)\"");
    private static final Pattern PARA_RANGE = Pattern.compile(
            "<ParagraphStyleRange\\s*([^>]*)>(.*?)</ParagraphStyleRange>", Pattern.DOTALL);
    private static final Pattern CHAR_RANGE = Pattern.compile(
            "<CharacterStyleRange\\s*([^>]*)>(.*?)</CharacterStyleRange>", Pattern.DOTALL);
    private static final Pattern CONTENT_TAG = Pattern.compile("<Content>(.*?)</Content>", Pattern.DOTALL);
    private static final Pattern TABLE_CELL = Pattern.compile("<Cell\\s+([^>]*)>(.*?)</Cell>", Pattern.DOTALL);

    public ImportResult importFile(byte[] fileBytes, String fileName, ImportTarget target, CoverPageDesign fallbackBase)
            throws IOException {
        return importFile(fileBytes, fileName, target, fallbackBase, -1, -1, false);
    }

    public ImportResult importFile(byte[] fileBytes, String fileName, ImportTarget target, CoverPageDesign fallbackBase,
                                   int expectedFrontCount, int expectedBackCount, boolean exactLayout)
            throws IOException {
        if (fileBytes == null || fileBytes.length == 0) {
            throw new IllegalArgumentException("Please select a non-empty PDF or IDML file.");
        }
        String lowerName = fileName == null ? "" : fileName.trim().toLowerCase(Locale.ROOT);
        boolean isPdf = lowerName.endsWith(".pdf") || startsWithPdfMagic(fileBytes);
        boolean isIdml = lowerName.endsWith(".idml") || (!isPdf && startsWithZipMagic(fileBytes));

        if (!isPdf && !isIdml) {
            throw new IllegalArgumentException("Unsupported file type. Please upload a .pdf or .idml cover page file.");
        }

        String sourceType = isPdf ? "PDF" : "IDML";
        List<ExtractedPage> pages = isPdf ? extractPdfPages(fileBytes) : extractIdmlPages(fileBytes);
        if (pages.isEmpty()) {
            throw new IllegalArgumentException("No pages were found in the uploaded " + sourceType + " file.");
        }

        int totalSegments = pages.stream().mapToInt(p -> p.segments().size()).sum();
        if (totalSegments == 0) {
            throw new IllegalArgumentException(isPdf
                    ? "No selectable text was found in this PDF (it may be a scanned image). Please upload a text-based PDF or IDML file."
                    : "No editable text frames were found in this IDML file.");
        }

        CoverPageDesign base = (fallbackBase == null ? CoverPageDesign.defaultBooklet("", "", "") : fallbackBase).normalized();
        List<String> warnings = new ArrayList<>();
        ImportTarget effectiveTarget = target == null ? ImportTarget.AUTO : target;

        if (exactLayout) {
            List<String> backdrops = List.of();
            if (isPdf) {
                try {
                    backdrops = CoverPagePdfBackdropRenderer.renderTextFreeBackdrops(fileBytes);
                } catch (Exception ex) {
                    warnings.add("Could not render PDF background graphics (" + ex.getMessage() + "); text overlays loaded without background image.");
                }
            }
            return buildExactLayoutImportResult(pages, backdrops, sourceType, effectiveTarget, base,
                    expectedFrontCount, expectedBackCount, warnings);
        }

        ExtractedPage frontPage = null;
        ExtractedPage backPage = null;

        if (pages.size() == 1) {
            switch (effectiveTarget) {
                case BACK, BACK_ONLY -> backPage = pages.get(0);
                case AUTO, FRONT, FRONT_ONLY, BOTH, FRONT_THEN_BACK, BACK_THEN_FRONT -> frontPage = pages.get(0);
            }
            if (effectiveTarget == ImportTarget.AUTO && looksLikeBackCover(pages.get(0)) && !looksLikeFrontCover(pages.get(0))) {
                backPage = pages.get(0);
                frontPage = null;
                warnings.add("Single page detected as a Back Cover (contained OMR example or continuation instructions).");
            }
        } else {
            ExtractedPage first = pages.get(0);
            ExtractedPage second = pages.get(1);
            ExtractedPage last = pages.get(pages.size() - 1);
            if (pages.size() > 2) {
                if (effectiveTarget == ImportTarget.AUTO && !looksLikeBackCover(second) && (looksLikeBackCover(last) || second.segments().isEmpty())) {
                    warnings.add("File has " + pages.size() + " pages; imported first page as Front Cover and last page as Back Cover.");
                } else {
                    warnings.add("File has " + pages.size() + " pages; imported cover pages from the first 2 pages (use target selector if needed).");
                }
            }
            switch (effectiveTarget) {
                case FRONT, FRONT_ONLY -> frontPage = first;
                case BACK, BACK_ONLY -> backPage = looksLikeBackCover(last) ? last : (looksLikeBackCover(second) ? second : first);
                case BOTH, FRONT_THEN_BACK -> {
                    frontPage = first;
                    backPage = second;
                }
                case BACK_THEN_FRONT -> {
                    backPage = first;
                    frontPage = second;
                }
                case AUTO -> {
                    if (pages.size() > 2 && !looksLikeBackCover(second) && (looksLikeBackCover(last) || second.segments().isEmpty())) {
                        frontPage = first;
                        backPage = last.segments().isEmpty() ? null : last;
                    } else if (isLikelyBackBeforeFront(first, second)) {
                        backPage = first;
                        frontPage = second;
                        warnings.add("Detected spread order: Page 1 as Back Cover, Page 2 as Front Cover.");
                    } else {
                        frontPage = first;
                        backPage = second;
                    }
                }
            }
        }

        boolean bilingual = (frontPage != null && pageHasDevanagari(frontPage))
                || (backPage != null && pageHasDevanagari(backPage));

        if (frontPage == null && backPage == null) {
            throw new IllegalArgumentException("Could not determine which page to import.");
        }

        // Start from blank front/back sections when importing that side, preserving the other side from base
        FrontParsed front = frontPage != null ? parseFrontPage(frontPage, bilingual) : null;
        BackParsed back = backPage != null ? parseBackPage(backPage, bilingual) : null;

        CoverPageDesign merged = new CoverPageDesign(
                bilingual,
                front != null ? front.showQrCode : base.showQrCode(),
                front != null ? front.paperCode : base.paperCode(),
                front != null ? front.bookletNumberLabel : base.bookletNumberLabel(),
                front != null ? front.bookletNumber : base.bookletNumber(),
                front != null ? front.showWatermark : (back != null ? back.showWatermark : base.showWatermark()),
                front != null ? front.examTitle : base.examTitle(),
                front != null ? front.courseTitle : base.courseTitle(),
                front != null ? front.subjectSubtitle : base.subjectSubtitle(),
                front != null ? front.seriesLabel : base.seriesLabel(),
                front != null && !front.series.isBlank() ? front.series : base.series(),
                base.availableSeries(),
                front != null ? front.timeEn : base.timeEn(),
                front != null ? front.timeHi : base.timeHi(),
                front != null ? front.maxMarksEn : base.maxMarksEn(),
                front != null ? front.maxMarksHi : base.maxMarksHi(),
                front != null ? front.invigilatorLabelEn : base.invigilatorLabelEn(),
                front != null ? front.invigilatorLabelHi : base.invigilatorLabelHi(),
                front != null ? front.candidateHeadingEn : base.candidateHeadingEn(),
                front != null ? front.candidateHeadingHi : base.candidateHeadingHi(),
                front != null ? front.candidateFields : base.candidateFields(),
                front != null ? front.instructionsTitleEn : base.frontInstructionsTitleEn(),
                front != null ? front.instructionsTitleHi : base.frontInstructionsTitleHi(),
                front != null ? front.instructions : base.frontInstructions(),
                front != null ? front.footerNoteEn : base.frontFooterNoteEn(),
                front != null ? front.footerNoteHi : base.frontFooterNoteHi(),
                front != null ? front.customBlocks : base.frontCustomBlocks(),
                back != null ? back.showQrCode : base.backShowQrCode(),
                back != null ? back.instructionsTitleEn : base.backInstructionsTitleEn(),
                back != null ? back.instructionsTitleHi : base.backInstructionsTitleHi(),
                back != null ? back.instructionsBeforeExample : base.backInstructionsBeforeExample(),
                back != null ? back.showOmrExample : base.showOmrExample(),
                back != null ? back.omrExampleTitleEn : base.omrExampleTitleEn(),
                back != null ? back.omrExampleTitleHi : base.omrExampleTitleHi(),
                back != null ? back.omrExampleNoteEn : base.omrExampleNoteEn(),
                back != null ? back.omrExampleNoteHi : base.omrExampleNoteHi(),
                back != null ? back.instructionsAfterExample : base.backInstructionsAfterExample(),
                back != null ? back.customBlocks : base.backCustomBlocks(),
                Map.of()
        ).normalized();

        if (front != null && front.customBlocks.size() > 0) {
            warnings.add(front.customBlocks.size() + " additional front-cover text block(s) preserved under Custom Text Areas so nothing was lost.");
        }
        if (back != null && back.customBlocks.size() > 0) {
            warnings.add(back.customBlocks.size() + " additional back-cover text block(s) preserved under Custom Text Areas so nothing was lost.");
        }
        if (front != null && front.fieldsExtracted < 3) {
            warnings.add("Only a few structured front fields matched automatically — remaining text was placed in Custom Text Areas for easy editing.");
        }

        return new ImportResult(
                merged,
                frontPage != null,
                backPage != null,
                sourceType,
                pages.size(),
                bilingual,
                front != null ? front.fieldsExtracted : 0,
                back != null ? back.fieldsExtracted : 0,
                warnings
        );
    }

    private ImportResult buildExactLayoutImportResult(
            List<ExtractedPage> pages,
            List<String> backdrops,
            String sourceType,
            ImportTarget target,
            CoverPageDesign base,
            int expectedFrontCount,
            int expectedBackCount,
            List<String> warnings
    ) {
        int currentFront = expectedFrontCount >= 0
                ? expectedFrontCount
                : (base.frontCoverPageCount() != null ? base.frontCoverPageCount() : Math.max(1, base.frontPages().size()));
        int currentBack = expectedBackCount >= 0
                ? expectedBackCount
                : (base.backCoverPageCount() != null ? base.backCoverPageCount() : Math.max(1, base.backPages().size()));

        List<CoverPageItem> nextFront = new ArrayList<>(base.effectiveFrontPages(currentFront));
        List<CoverPageItem> nextBack = new ArrayList<>(base.effectiveBackPages(currentBack));
        boolean importedFront = false;
        boolean importedBack = false;
        int frontElements = 0;
        int backElements = 0;

        ImportTarget mode = switch (target) {
            case FRONT, FRONT_ONLY -> ImportTarget.FRONT;
            case BACK, BACK_ONLY -> ImportTarget.BACK;
            case BACK_THEN_FRONT -> ImportTarget.BACK_THEN_FRONT;
            case BOTH, FRONT_THEN_BACK, AUTO -> ImportTarget.BOTH;
        };

        if (mode == ImportTarget.FRONT) {
            importedFront = true;
            int needed = Math.max(currentFront, pages.size());
            while (nextFront.size() < needed) {
                int idx = nextFront.size() + 1;
                nextFront.add(CoverPageItem.blankPage("front-" + idx, "Front Cover " + idx, ""));
            }
            for (int i = 0; i < pages.size(); i++) {
                CoverPageItem item = toExactLayoutItem(pages.get(i), backdropAt(backdrops, i),
                        "front-" + (i + 1), "Front Cover " + (i + 1));
                nextFront.set(i, item);
                frontElements += item.layoutElements().size();
            }
        } else if (mode == ImportTarget.BACK) {
            importedBack = true;
            int needed = Math.max(currentBack, pages.size());
            while (nextBack.size() < needed) {
                int idx = nextBack.size() + 1;
                nextBack.add(CoverPageItem.blankPage("back-" + idx, "Back Cover " + idx, "FOR ROUGH WORK ONLY"));
            }
            for (int i = 0; i < pages.size(); i++) {
                CoverPageItem item = toExactLayoutItem(pages.get(i), backdropAt(backdrops, i),
                        "back-" + (i + 1), "Back Cover " + (i + 1));
                nextBack.set(i, item);
                backElements += item.layoutElements().size();
            }
        } else if (mode == ImportTarget.BACK_THEN_FRONT) {
            int fTarget = Math.max(1, currentFront);
            int bTarget = Math.max(1, currentBack);
            while (nextFront.size() < fTarget) {
                int idx = nextFront.size() + 1;
                nextFront.add(CoverPageItem.blankPage("front-" + idx, "Front Cover " + idx, ""));
            }
            while (nextBack.size() < bTarget) {
                int idx = nextBack.size() + 1;
                nextBack.add(CoverPageItem.blankPage("back-" + idx, "Back Cover " + idx, "FOR ROUGH WORK ONLY"));
            }
            if (!pages.isEmpty()) {
                CoverPageItem bItem = toExactLayoutItem(pages.get(0), backdropAt(backdrops, 0), "back-1", "Back Cover 1");
                nextBack.set(0, bItem);
                importedBack = true;
                backElements += bItem.layoutElements().size();
            }
            if (pages.size() >= 2) {
                CoverPageItem fItem = toExactLayoutItem(pages.get(1), backdropAt(backdrops, 1), "front-1", "Front Cover 1");
                nextFront.set(0, fItem);
                importedFront = true;
                frontElements += fItem.layoutElements().size();
            }
        } else {
            // BOTH: strictly honour user's configured front + back counts (e.g. 2 front + 2 back = 4 pages)
            int fTarget = Math.max(1, currentFront);
            int bTarget = Math.max(0, currentBack);
            if (pages.size() > fTarget + bTarget) {
                bTarget = Math.max(bTarget, pages.size() - fTarget);
            }
            while (nextFront.size() < fTarget) {
                int idx = nextFront.size() + 1;
                nextFront.add(CoverPageItem.blankPage("front-" + idx, "Front Cover " + idx, ""));
            }
            while (nextBack.size() < bTarget) {
                int idx = nextBack.size() + 1;
                nextBack.add(CoverPageItem.blankPage("back-" + idx, "Back Cover " + idx, "FOR ROUGH WORK ONLY"));
            }
            if (pages.size() == 1) {
                CoverPageItem fItem = toExactLayoutItem(pages.get(0), backdropAt(backdrops, 0), "front-1", "Front Cover 1");
                nextFront.set(0, fItem);
                importedFront = true;
                frontElements += fItem.layoutElements().size();
            } else if (pages.size() == 2 && fTarget >= 1 && bTarget >= 1 && target == ImportTarget.BOTH) {
                // 2-page PDF imported as BOTH with e.g. 2 front + 2 back:
                // Place page 1 -> Front Cover 1, page 2 -> Back Cover 1 (preserving Front 2 & Back 2).
                CoverPageItem fItem = toExactLayoutItem(pages.get(0), backdropAt(backdrops, 0), "front-1", "Front Cover 1");
                CoverPageItem bItem = toExactLayoutItem(pages.get(1), backdropAt(backdrops, 1), "back-1", "Back Cover 1");
                nextFront.set(0, fItem);
                nextBack.set(0, bItem);
                importedFront = true;
                importedBack = true;
                frontElements += fItem.layoutElements().size();
                backElements += bItem.layoutElements().size();
                if (fTarget > 1 || bTarget > 1) {
                    warnings.add("Mapped Page 1 → Front Cover 1 and Page 2 → Back Cover 1 within your "
                            + fTarget + " front + " + bTarget + " back page layout.");
                }
            } else {
                // Fill front slots first, then back slots
                int cursor = 0;
                for (int i = 0; i < fTarget && cursor < pages.size(); i++, cursor++) {
                    CoverPageItem fItem = toExactLayoutItem(pages.get(cursor), backdropAt(backdrops, cursor),
                            "front-" + (i + 1), "Front Cover " + (i + 1));
                    nextFront.set(i, fItem);
                    importedFront = true;
                    frontElements += fItem.layoutElements().size();
                }
                for (int i = 0; i < bTarget && cursor < pages.size(); i++, cursor++) {
                    CoverPageItem bItem = toExactLayoutItem(pages.get(cursor), backdropAt(backdrops, cursor),
                            "back-" + (i + 1), "Back Cover " + (i + 1));
                    nextBack.set(i, bItem);
                    importedBack = true;
                    backElements += bItem.layoutElements().size();
                }
            }
        }

        boolean bilingual = pages.stream().anyMatch(CoverPageFileImporter::pageHasDevanagari);
        CoverPageDesign updated = new CoverPageDesign(
                bilingual || base.bilingual(),
                base.showQrCode(),
                base.paperCode(),
                base.bookletNumberLabel(),
                base.bookletNumber(),
                base.showWatermark(),
                base.examTitle(),
                base.courseTitle(),
                base.subjectSubtitle(),
                base.seriesLabel(),
                base.series(),
                base.availableSeries(),
                base.timeEn(),
                base.timeHi(),
                base.maxMarksEn(),
                base.maxMarksHi(),
                base.invigilatorLabelEn(),
                base.invigilatorLabelHi(),
                base.candidateHeadingEn(),
                base.candidateHeadingHi(),
                base.candidateFields(),
                base.frontInstructionsTitleEn(),
                base.frontInstructionsTitleHi(),
                base.frontInstructions(),
                base.frontFooterNoteEn(),
                base.frontFooterNoteHi(),
                base.frontCustomBlocks(),
                base.backShowQrCode(),
                base.backInstructionsTitleEn(),
                base.backInstructionsTitleHi(),
                base.backInstructionsBeforeExample(),
                base.showOmrExample(),
                base.omrExampleTitleEn(),
                base.omrExampleTitleHi(),
                base.omrExampleNoteEn(),
                base.omrExampleNoteHi(),
                base.backInstructionsAfterExample(),
                base.backCustomBlocks(),
                base.seriesOverrides(),
                nextFront.size(),
                nextBack.size(),
                nextFront,
                nextBack
        ).normalized();

        return new ImportResult(
                updated,
                importedFront || !nextFront.isEmpty(),
                importedBack || !nextBack.isEmpty(),
                sourceType,
                pages.size(),
                bilingual,
                frontElements,
                backElements,
                warnings
        );
    }

    private static String backdropAt(List<String> backdrops, int idx) {
        return idx >= 0 && idx < backdrops.size() ? backdrops.get(idx) : null;
    }

    private static CoverPageItem toExactLayoutItem(ExtractedPage page, String backdropDataUrl, String id, String label) {
        double pw = page.width() > 0 ? page.width() : 595.28;
        double ph = page.height() > 0 ? page.height() : 841.89;
        List<CoverPageItem.PositionedTextElement> elements = new ArrayList<>();
        int idx = 1;
        for (Segment s : page.segments().stream()
                .filter(seg -> seg.text() != null && !seg.text().isBlank())
                .sorted(Comparator.comparingDouble(Segment::y).thenComparingDouble(Segment::x))
                .toList()) {
            double fs = Math.max(6.0, Math.min(48.0, s.fontSize() > 0 ? s.fontSize() : 10.0));
            // PDFTextStripper YDirAdj is baseline; shift up by ascent so overlay aligns pixel-exact with backdrop
            double topY = Math.max(0.0, s.y() - fs * 0.82);
            double w = Math.max(18.0, Math.min(pw - s.x(), s.w() + 6.0));
            double h = Math.max(fs * 1.25, s.h() + 2.0);
            elements.add(new CoverPageItem.PositionedTextElement(
                    id + "-el-" + idx++,
                    round2(Math.max(0.0, s.x())),
                    round2(topY),
                    round2(w),
                    round2(h),
                    round2(pw),
                    round2(ph),
                    s.text(),
                    round2(fs),
                    s.bold(),
                    false,
                    normalizeAlign(s.align()),
                    s.red() ? "#c81e1e" : "#111111",
                    0.0
            ));
        }
        return CoverPageItem.exactLayoutPage(id, label, backdropDataUrl, elements);
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    // -------------------------------------------------------------------------
    // PDF extraction (Apache PDFBox 3.x)
    // -------------------------------------------------------------------------

    List<ExtractedPage> extractPdfPages(byte[] pdfBytes) throws IOException {
        List<ExtractedPage> result = new ArrayList<>();
        try (PDDocument doc = Loader.loadPDF(pdfBytes)) {
            int total = doc.getNumberOfPages();
            for (int p = 0; p < total; p++) {
                PDPage page = doc.getPage(p);
                PDRectangle mediaBox = page.getCropBox() != null ? page.getCropBox() : page.getMediaBox();
                double pageW = mediaBox.getWidth();
                double pageH = mediaBox.getHeight();
                // Support landscape spreads (2 side-by-side A4 pages on one PDF sheet)
                boolean landscapeSpread = pageW > pageH * 1.25;

                List<Segment> rawSegments = collectPdfSegments(doc, p + 1);
                if (landscapeSpread) {
                    double mid = pageW / 2.0;
                    List<Segment> left = new ArrayList<>();
                    List<Segment> right = new ArrayList<>();
                    for (Segment s : rawSegments) {
                        if (s.centerX() < mid) {
                            left.add(s);
                        } else {
                            right.add(new Segment(s.x() - mid, s.y(), s.w(), s.h(), s.text(),
                                    s.fontSize(), s.bold(), s.align(), s.red(), s.watermarkLike(), s.sourceOrder()));
                        }
                    }
                    result.add(new ExtractedPage(result.size(), mid, pageH, left,
                            false, detectOmrBubbles(left)));
                    result.add(new ExtractedPage(result.size(), mid, pageH, right,
                            false, detectOmrBubbles(right)));
                } else {
                    result.add(new ExtractedPage(result.size(), pageW, pageH, rawSegments,
                            false, detectOmrBubbles(rawSegments)));
                }
            }
        }
        return result;
    }

    private List<Segment> collectPdfSegments(PDDocument doc, int oneBasedPage) throws IOException {
        List<TextRun> runs = new ArrayList<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void writeString(String string, List<TextPosition> textPositions) throws IOException {
                if (textPositions == null || textPositions.isEmpty()) {
                    return;
                }
                // Split by large horizontal gaps so left/right columns stay separate
                List<TextPosition> current = new ArrayList<>();
                TextPosition prev = null;
                for (TextPosition tp : textPositions) {
                    String ch = tp.getUnicode();
                    if (ch == null || ch.isEmpty()) {
                        continue;
                    }
                    if (prev != null) {
                        double dy = Math.abs(tp.getYDirAdj() - prev.getYDirAdj());
                        double gap = tp.getXDirAdj() - (prev.getXDirAdj() + prev.getWidthDirAdj());
                        double gapThreshold = Math.max(18.0, prev.getFontSizeInPt() * 2.1);
                        if (dy > 4.0 || gap > gapThreshold) {
                            flushRun(current, runs);
                            current.clear();
                        }
                    }
                    current.add(tp);
                    prev = tp;
                }
                flushRun(current, runs);
            }
        };
        stripper.setSortByPosition(true);
        stripper.setStartPage(oneBasedPage);
        stripper.setEndPage(oneBasedPage);
        stripper.getText(doc);

        // Merge runs on the same baseline whose gap is small (handles PDFs where writeString splits words/glyphs)
        runs.sort(Comparator.comparingDouble((TextRun r) -> Math.round(r.y / 3.0) * 3.0).thenComparingDouble(r -> r.x));
        List<Segment> segments = new ArrayList<>();
        int order = 0;
        TextRun acc = null;
        for (TextRun r : runs) {
            if (r.text.isBlank()) {
                continue;
            }
            if (acc != null
                    && Math.abs(r.y - acc.y) <= Math.max(3.5, Math.min(r.fontSize, acc.fontSize) * 0.4)
                    && (r.x - (acc.x + acc.w)) <= Math.max(14.0, Math.min(r.fontSize, acc.fontSize) * 1.6)
                    && (r.x - (acc.x + acc.w)) >= -6.0
                    && Math.abs(r.fontSize - acc.fontSize) <= 6.0) {
                double gap = r.x - (acc.x + acc.w);
                String join = (gap > 1.5 && !acc.text.endsWith(" ") && !r.text.startsWith(" ")) ? " " : "";
                acc = new TextRun(
                        acc.x,
                        Math.min(acc.y, r.y),
                        Math.max(acc.x + acc.w, r.x + r.w) - acc.x,
                        Math.max(acc.h, r.h),
                        acc.text + join + r.text,
                        Math.max(acc.fontSize, r.fontSize),
                        acc.bold || r.bold,
                        acc.rotated || r.rotated
                );
            } else {
                if (acc != null) {
                    segments.add(toSegment(acc, order++));
                }
                acc = r;
            }
        }
        if (acc != null) {
            segments.add(toSegment(acc, order));
        }
        return segments;
    }

    private record TextRun(double x, double y, double w, double h, String text, double fontSize, boolean bold, boolean rotated) {
    }

    private static void flushRun(List<TextPosition> positions, List<TextRun> out) {
        if (positions.isEmpty()) {
            return;
        }
        StringBuilder sb = new StringBuilder();
        StringBuilder subBuf = new StringBuilder();
        Boolean curLegacy = null;
        double minX = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxH = 0;
        double maxFont = 0;
        boolean bold = false;
        boolean rotated = false;
        for (TextPosition tp : positions) {
            String u = tp.getUnicode();
            String fnRaw = tp.getFont() != null && tp.getFont().getName() != null ? tp.getFont().getName() : "";
            boolean isLegacy = KrutiDevToUnicodeConverter.isLegacyHindiFont(fnRaw);
            if (u != null) {
                if (curLegacy != null && curLegacy != isLegacy) {
                    sb.append(KrutiDevToUnicodeConverter.convertIfLegacy(subBuf.toString(), curLegacy));
                    subBuf.setLength(0);
                }
                curLegacy = isLegacy;
                subBuf.append(u);
            }
            double x = tp.getXDirAdj();
            double y = tp.getYDirAdj();
            double w = Math.max(0, tp.getWidthDirAdj());
            double h = Math.max(0, tp.getHeightDir());
            minX = Math.min(minX, x);
            maxX = Math.max(maxX, x + w);
            minY = Math.min(minY, y);
            maxH = Math.max(maxH, h);
            double fs = tp.getFontSizeInPt() > 0 ? tp.getFontSizeInPt() : Math.max(h, 10.0);
            maxFont = Math.max(maxFont, fs);
            if (!fnRaw.isEmpty()) {
                String fn = fnRaw.toLowerCase(Locale.ROOT);
                if (fn.contains("bold") || fn.contains("black") || fn.contains("heavy") || fn.contains("demi")) {
                    bold = true;
                }
            }
            if (tp.getDir() != 0f) {
                rotated = true;
            }
        }
        if (subBuf.length() > 0) {
            sb.append(KrutiDevToUnicodeConverter.convertIfLegacy(subBuf.toString(), Boolean.TRUE.equals(curLegacy)));
        }
        String text = cleanSpaces(sb.toString());
        if (!text.isEmpty()) {
            out.add(new TextRun(minX, minY, Math.max(1.0, maxX - minX), Math.max(1.0, maxH), text, maxFont, bold, rotated));
        }
    }

    private static Segment toSegment(TextRun r, int order) {
        return new Segment(r.x, r.y, r.w, r.h, r.text, r.fontSize, r.bold, "left", false,
                r.rotated && r.fontSize >= 18.0, order);
    }

    // -------------------------------------------------------------------------
    // IDML extraction (ZIP + XML)
    // -------------------------------------------------------------------------

    List<ExtractedPage> extractIdmlPages(byte[] idmlBytes) throws IOException {
        Map<String, byte[]> files = unzip(idmlBytes);
        byte[] designMapBytes = files.get("designmap.xml");
        if (designMapBytes == null) {
            throw new IllegalArgumentException("Not a valid IDML file (missing designmap.xml).");
        }
        String designMap = new String(designMapBytes, StandardCharsets.UTF_8);

        List<String> spreadPaths = new ArrayList<>();
        Matcher spreadMatcher = SPREAD_REF.matcher(designMap);
        while (spreadMatcher.find()) {
            spreadPaths.add(spreadMatcher.group(1));
        }
        if (spreadPaths.isEmpty()) {
            // Fallback: sort Spreads/*.xml entries
            files.keySet().stream()
                    .filter(k -> k.startsWith("Spreads/") && k.endsWith(".xml"))
                    .sorted()
                    .forEach(spreadPaths::add);
        }

        Map<String, String> storyXmlById = new HashMap<>();
        for (Map.Entry<String, byte[]> entry : files.entrySet()) {
            if (entry.getKey().startsWith("Stories/") && entry.getKey().endsWith(".xml")) {
                String xml = new String(entry.getValue(), StandardCharsets.UTF_8);
                Matcher selfM = Pattern.compile("<Story\\s+[^>]*Self=\"([^\"]+)\"").matcher(xml);
                if (selfM.find()) {
                    storyXmlById.put(selfM.group(1), xml);
                }
            }
        }

        List<ExtractedPage> pages = new ArrayList<>();
        for (String spreadPath : spreadPaths) {
            byte[] spreadBytes = files.get(spreadPath);
            if (spreadBytes == null) {
                continue;
            }
            String spreadXml = new String(spreadBytes, StandardCharsets.UTF_8);
            List<PageBounds> pageBoundsList = parseIdmlPages(spreadXml);
            if (pageBoundsList.isEmpty()) {
                pageBoundsList.add(new PageBounds(-297.64, -420.945, 595.28, 841.89));
            }

            // Collect rectangles & ovals per page for QR / OMR bubble detection
            int[] smallRectsPerPage = new int[pageBoundsList.size()];
            int[] smallOvalsPerPage = new int[pageBoundsList.size()];
            Matcher rectM = RECT_BLOCK.matcher(spreadXml);
            while (rectM.find()) {
                String attrs = rectM.group(1);
                double[] t = parseTransform(attr(attrs, "ItemTransform"));
                Rect r = parsePathBounds(rectM.group(0), t);
                if (r != null && r.w > 0 && r.w < 20 && r.h > 0 && r.h < 20) {
                    int idx = findPageIndex(pageBoundsList, r.x + r.w / 2.0);
                    if (idx >= 0) smallRectsPerPage[idx]++;
                }
            }
            Matcher ovalM = OVAL_BLOCK.matcher(spreadXml);
            while (ovalM.find()) {
                String attrs = ovalM.group(1);
                double[] t = parseTransform(attr(attrs, "ItemTransform"));
                Rect r = parsePathBounds(ovalM.group(0), t);
                if (r != null && r.w >= 6 && r.w <= 30 && r.h >= 6 && r.h <= 30) {
                    int idx = findPageIndex(pageBoundsList, r.x + r.w / 2.0);
                    if (idx >= 0) smallOvalsPerPage[idx]++;
                }
            }

            List<List<Segment>> pageSegments = new ArrayList<>();
            for (int i = 0; i < pageBoundsList.size(); i++) {
                pageSegments.add(new ArrayList<>());
            }

            int order = 0;
            Matcher frameM = TEXT_FRAME_BLOCK.matcher(spreadXml);
            while (frameM.find()) {
                String attrs = frameM.group(1);
                String body = frameM.group(2);
                String storyId = attr(attrs, "ParentStory");
                String storyXml = storyXmlById.get(storyId);
                if (storyXml == null) {
                    continue;
                }
                double[] t = parseTransform(attr(attrs, "ItemTransform"));
                boolean rotated = Math.abs(t[1]) > 0.5 || Math.abs(t[2]) > 0.5;
                Rect box = parsePathBounds(body, t);
                if (box == null) {
                    box = new Rect(t[4], t[5], 200, 20);
                }
                int pIdx = findPageIndex(pageBoundsList, box.x + box.w / 2.0);
                PageBounds pb = pageBoundsList.get(Math.max(0, pIdx));
                double relX = box.x - pb.x;
                double relY = box.y - pb.y;

                List<StoryPara> paras = parseStoryParagraphs(storyXml);
                double lineStep = paras.size() > 1 ? Math.max(10.0, Math.min(20.0, box.h / paras.size())) : 12.0;
                double curY = relY;
                for (StoryPara para : paras) {
                    String txt = cleanSpaces(para.text);
                    if (!txt.isEmpty()) {
                        boolean watermarkLike = (rotated && para.fontSize >= 14.0)
                                || (para.fillTint > 0 && para.fillTint <= 35.0 && para.fontSize >= 16.0);
                        pageSegments.get(Math.max(0, pIdx)).add(new Segment(
                                relX,
                                curY,
                                Math.max(1.0, box.w),
                                Math.max(10.0, lineStep),
                                txt,
                                para.fontSize,
                                para.bold,
                                para.align,
                                para.red,
                                watermarkLike,
                                order++
                        ));
                    }
                    curY += para.leading > 0 ? para.leading : lineStep;
                }
            }

            for (int i = 0; i < pageBoundsList.size(); i++) {
                PageBounds pb = pageBoundsList.get(i);
                List<Segment> segs = pageSegments.get(i);
                segs.sort(Comparator.comparingDouble(Segment::y).thenComparingDouble(Segment::x));
                boolean hasQr = smallRectsPerPage[i] >= 6;
                boolean hasOmr = smallOvalsPerPage[i] >= 6 || detectOmrBubbles(segs);
                pages.add(new ExtractedPage(pages.size(), pb.w, pb.h, segs, hasQr, hasOmr));
            }
        }
        return pages;
    }

    private record PageBounds(double x, double y, double w, double h) {
    }

    private record Rect(double x, double y, double w, double h) {
    }

    private record StoryPara(String text, double fontSize, double leading, boolean bold, String align, boolean red, double fillTint) {
    }

    private static List<PageBounds> parseIdmlPages(String spreadXml) {
        List<PageBounds> pages = new ArrayList<>();
        Matcher m = PAGE_TAG.matcher(spreadXml);
        while (m.find()) {
            String attrs = m.group(1);
            String geo = attr(attrs, "GeometricBounds");
            double[] t = parseTransform(attr(attrs, "ItemTransform"));
            double top = 0, left = 0, bottom = 841.89, right = 595.28;
            if (geo != null && !geo.isBlank()) {
                String[] parts = geo.trim().split("\\s+");
                if (parts.length == 4) {
                    top = parseDouble(parts[0], 0);
                    left = parseDouble(parts[1], 0);
                    bottom = parseDouble(parts[2], 841.89);
                    right = parseDouble(parts[3], 595.28);
                }
            }
            double x = left + t[4];
            double y = top + t[5];
            pages.add(new PageBounds(x, y, Math.max(100, right - left), Math.max(100, bottom - top)));
        }
        pages.sort(Comparator.comparingDouble(PageBounds::x));
        return pages;
    }

    private static int findPageIndex(List<PageBounds> pages, double centerX) {
        for (int i = 0; i < pages.size(); i++) {
            PageBounds pb = pages.get(i);
            if (centerX >= pb.x - 10 && centerX <= pb.x + pb.w + 10) {
                return i;
            }
        }
        int closest = 0;
        double bestDist = Double.MAX_VALUE;
        for (int i = 0; i < pages.size(); i++) {
            double d = Math.abs(centerX - (pages.get(i).x + pages.get(i).w / 2.0));
            if (d < bestDist) {
                bestDist = d;
                closest = i;
            }
        }
        return closest;
    }

    private static List<StoryPara> parseStoryParagraphs(String storyXml) {
        List<StoryPara> out = new ArrayList<>();
        // If the story contains tables, extract each cell's text first so nothing in a table is dropped.
        if (storyXml.contains("<Table ")) {
            Matcher cellM = TABLE_CELL.matcher(storyXml);
            while (cellM.find()) {
                parseParagraphRanges(cellM.group(2), out);
            }
            // Also extract any text outside the table
            String withoutTable = storyXml.replaceAll("(?s)<Table\\s.*?</Table>", "");
            parseParagraphRanges(withoutTable, out);
        } else {
            parseParagraphRanges(storyXml, out);
        }
        return out;
    }

    private static void parseParagraphRanges(String xml, List<StoryPara> out) {
        Matcher paraM = PARA_RANGE.matcher(xml);
        while (paraM.find()) {
            String pAttrs = paraM.group(1);
            String pBody = paraM.group(2);
            String justification = attr(pAttrs, "Justification");
            String align = switch (justification == null ? "" : justification) {
                case "CenterAlign", "CenterJustified" -> "center";
                case "RightAlign", "RightJustified" -> "right";
                default -> "left";
            };
            double leading = 0;
            Matcher leadM = Pattern.compile("<Leading[^>]*>([\\d.]+)</Leading>").matcher(pBody);
            if (leadM.find()) {
                leading = parseDouble(leadM.group(1), 0);
            }

            StringBuilder curText = new StringBuilder();
            double fontSize = 10.0;
            boolean bold = false;
            boolean red = false;
            double fillTint = 100.0;

            Matcher charM = CHAR_RANGE.matcher(pBody);
            while (charM.find()) {
                String cAttrs = charM.group(1);
                String cBody = charM.group(2);
                String fsAttr = attr(cAttrs, "PointSize");
                double runFs = fsAttr != null ? parseDouble(fsAttr, fontSize) : fontSize;
                String styleAttr = attr(cAttrs, "FontStyle");
                boolean runBold = styleAttr != null && styleAttr.toLowerCase(Locale.ROOT).contains("bold");
                String fillAttr = attr(cAttrs, "FillColor");
                boolean runRed = fillAttr != null && (fillAttr.contains("M=100 Y=100") || fillAttr.toLowerCase(Locale.ROOT).contains("red"));
                String tintAttr = attr(cAttrs, "FillTint");
                double runTint = tintAttr != null ? parseDouble(tintAttr, 100.0) : 100.0;

                // Split on <Br /> elements inside Content / CharacterStyleRange
                String[] parts = cBody.split("<Br\\s*/>");
                for (int i = 0; i < parts.length; i++) {
                    Matcher contentM = CONTENT_TAG.matcher(parts[i]);
                    while (contentM.find()) {
                        String decoded = unescapeXml(contentM.group(1));
                        decoded = KrutiDevToUnicodeConverter.convertIfLegacy(decoded, false);
                        if (!decoded.isEmpty()) {
                            curText.append(decoded);
                            fontSize = Math.max(fontSize == 10.0 && curText.length() == decoded.length() ? runFs : fontSize, runFs);
                            bold = bold || runBold;
                            red = red || runRed;
                            fillTint = Math.min(fillTint, runTint);
                        }
                    }
                    if (i < parts.length - 1) {
                        String line = curText.toString();
                        if (!line.isBlank()) {
                            out.add(new StoryPara(line, fontSize, leading, bold, align, red, fillTint));
                        }
                        curText.setLength(0);
                        fontSize = 10.0;
                        bold = false;
                        red = false;
                        fillTint = 100.0;
                    }
                }
            }
            String line = curText.toString();
            if (!line.isBlank()) {
                out.add(new StoryPara(line, fontSize, leading, bold, align, red, fillTint));
            }
        }
    }

    private static double[] parseTransform(String raw) {
        double[] t = {1, 0, 0, 1, 0, 0};
        if (raw == null || raw.isBlank()) {
            return t;
        }
        String[] parts = raw.trim().split("\\s+");
        for (int i = 0; i < Math.min(6, parts.length); i++) {
            t[i] = parseDouble(parts[i], t[i]);
        }
        return t;
    }

    private static Rect parsePathBounds(String xml, double[] t) {
        Matcher m = PATH_POINT.matcher(xml);
        double minX = Double.MAX_VALUE, maxX = -Double.MAX_VALUE;
        double minY = Double.MAX_VALUE, maxY = -Double.MAX_VALUE;
        int count = 0;
        while (m.find()) {
            double lx = parseDouble(m.group(1), 0);
            double ly = parseDouble(m.group(2), 0);
            double gx = t[0] * lx + t[2] * ly + t[4];
            double gy = t[1] * lx + t[3] * ly + t[5];
            minX = Math.min(minX, gx);
            maxX = Math.max(maxX, gx);
            minY = Math.min(minY, gy);
            maxY = Math.max(maxY, gy);
            count++;
        }
        if (count < 2) {
            return null;
        }
        return new Rect(minX, minY, maxX - minX, maxY - minY);
    }

    // -------------------------------------------------------------------------
    // Structured front / back cover parsing
    // -------------------------------------------------------------------------

    private static class FrontParsed {
        boolean showQrCode;
        boolean showWatermark;
        String paperCode = "";
        String bookletNumberLabel = "";
        String bookletNumber = "";
        String examTitle = "";
        String courseTitle = "";
        String subjectSubtitle = "";
        String seriesLabel = "";
        String series = "A";
        String timeEn = "";
        String timeHi = "";
        String maxMarksEn = "";
        String maxMarksHi = "";
        String invigilatorLabelEn = "";
        String invigilatorLabelHi = "";
        String candidateHeadingEn = "";
        String candidateHeadingHi = "";
        List<CoverPageDesign.CandidateFieldItem> candidateFields = new ArrayList<>();
        String instructionsTitleEn = "";
        String instructionsTitleHi = "";
        List<CoverPageDesign.InstructionItem> instructions = new ArrayList<>();
        String footerNoteEn = "";
        String footerNoteHi = "";
        List<CoverPageDesign.CustomTextBlock> customBlocks = new ArrayList<>();
        int fieldsExtracted = 0;
    }

    private static class BackParsed {
        boolean showQrCode;
        boolean showWatermark;
        String instructionsTitleEn = "";
        String instructionsTitleHi = "";
        List<CoverPageDesign.InstructionItem> instructionsBeforeExample = new ArrayList<>();
        boolean showOmrExample;
        String omrExampleTitleEn = "";
        String omrExampleTitleHi = "";
        String omrExampleNoteEn = "";
        String omrExampleNoteHi = "";
        List<CoverPageDesign.InstructionItem> instructionsAfterExample = new ArrayList<>();
        List<CoverPageDesign.CustomTextBlock> customBlocks = new ArrayList<>();
        int fieldsExtracted = 0;
    }

    private FrontParsed parseFrontPage(ExtractedPage page, boolean bilingual) {
        FrontParsed fp = new FrontParsed();
        fp.showQrCode = page.hasQrLikeGraphic();

        List<Segment> segs = page.segments().stream()
                .filter(s -> !s.text().isBlank() && !UNDERLINE_ONLY.matcher(s.text()).matches())
                .sorted(Comparator.comparingDouble(Segment::y).thenComparingDouble(Segment::x))
                .toList();

        boolean[] used = new boolean[segs.size()];
        double pageH = page.height() > 0 ? page.height() : 842.0;
        double pageW = page.width() > 0 ? page.width() : 595.0;

        // 1. Watermark detection
        for (int i = 0; i < segs.size(); i++) {
            if (segs.get(i).watermarkLike()) {
                fp.showWatermark = true;
                if (fp.bookletNumber.isBlank() && DIGITS_BOOKLET.matcher(segs.get(i).text()).matches()) {
                    fp.bookletNumber = segs.get(i).text().trim();
                }
                used[i] = true;
            }
        }

        // 2. Locate Instructions Title Y so we cleanly separate header/candidate area from instructions area
        int instStartIdx = -1;
        double instStartY = pageH;
        for (int i = 0; i < segs.size(); i++) {
            if (used[i]) continue;
            String t = segs.get(i).text().trim();
            if (INSTRUCTIONS_TITLE_EN.matcher(t).matches()) {
                fp.instructionsTitleEn = t;
                used[i] = true;
                fp.fieldsExtracted++;
                if (instStartIdx < 0 || segs.get(i).y() < instStartY) {
                    instStartIdx = i;
                    instStartY = segs.get(i).y();
                }
            } else if (INSTRUCTIONS_TITLE_HI.matcher(t).matches()) {
                fp.instructionsTitleHi = t;
                used[i] = true;
                fp.fieldsExtracted++;
                if (instStartIdx < 0 || segs.get(i).y() < instStartY) {
                    instStartIdx = i;
                    instStartY = segs.get(i).y();
                }
            }
        }
        // Fallback: if no title, start instructions at first numbered item below top 35%
        if (instStartIdx < 0) {
            for (int i = 0; i < segs.size(); i++) {
                if (used[i]) continue;
                if (segs.get(i).y() > pageH * 0.35 && NUMBERED_ITEM.matcher(segs.get(i).text()).matches()) {
                    instStartIdx = i;
                    instStartY = segs.get(i).y() - 2;
                    break;
                }
            }
        }

        // 3. Footer note near bottom
        for (int i = segs.size() - 1; i >= 0; i--) {
            if (used[i]) continue;
            Segment s = segs.get(i);
            if (s.y() < pageH * 0.72) continue;
            String t = s.text().trim();
            if (FOOTER_NOTE_EN.matcher(t).find() && !s.hasDevanagari()) {
                if (fp.footerNoteEn.isBlank()) {
                    fp.footerNoteEn = t;
                    used[i] = true;
                    fp.fieldsExtracted++;
                }
            } else if (FOOTER_NOTE_HI.matcher(t).find()) {
                if (fp.footerNoteHi.isBlank()) {
                    fp.footerNoteHi = t;
                    used[i] = true;
                    fp.fieldsExtracted++;
                }
            }
        }

        // 4. Booklet number & label (top 30%)
        for (int i = 0; i < segs.size(); i++) {
            if (used[i]) continue;
            Segment s = segs.get(i);
            if (s.y() > pageH * 0.32) continue;
            String t = s.text().trim();
            if (BOOKLET_NO_LABEL.matcher(t).find()) {
                Matcher dm = DIGITS_BOOKLET.matcher(t);
                if (dm.find()) {
                    fp.bookletNumber = dm.group(1);
                    String label = cleanSpaces(t.replace(dm.group(1), "").replaceAll("[:\\-]+$", ""));
                    fp.bookletNumberLabel = label.isBlank() ? "Question Booklet Number" : label;
                } else {
                    fp.bookletNumberLabel = t;
                    // Look for nearby booklet digits (below/right within 45pt vertically)
                    for (int j = 0; j < segs.size(); j++) {
                        if (used[j] || j == i) continue;
                        Segment cand = segs.get(j);
                        if (Math.abs(cand.y() - s.y()) <= 45.0 && DIGITS_BOOKLET.matcher(cand.text().trim()).matches()) {
                            if (cand.x() > pageW * 0.4 || cand.red()) {
                                fp.bookletNumber = cand.text().trim();
                                used[j] = true;
                                break;
                            }
                        }
                    }
                }
                used[i] = true;
                fp.fieldsExtracted++;
            } else if (fp.bookletNumber.isBlank() && s.y() < pageH * 0.2 && (s.red() || s.x() > pageW * 0.6)
                    && DIGITS_BOOKLET.matcher(t).matches()) {
                fp.bookletNumber = t;
                used[i] = true;
                fp.fieldsExtracted++;
            }
        }

        // 5. Series label & letter (top 38%)
        for (int i = 0; i < segs.size(); i++) {
            if (used[i]) continue;
            Segment s = segs.get(i);
            if (s.y() > pageH * 0.38) continue;
            String t = s.text().trim();
            if (SERIES_LABEL.matcher(t).find() && t.length() <= 40) {
                fp.seriesLabel = t.replaceAll("[:\\-]+$", "").trim();
                used[i] = true;
                fp.fieldsExtracted++;
                // Extract trailing A/B/C/D if on same line
                Matcher trail = Pattern.compile("(?i)\\b(?:series|set)\\s*[:\\-]?\\s*([A-D])$").matcher(t);
                if (trail.find()) {
                    fp.series = trail.group(1).toUpperCase(Locale.ROOT);
                    fp.seriesLabel = cleanSpaces(t.substring(0, trail.end() - 1).replaceAll("[:\\-]+$", ""));
                } else {
                    for (int j = 0; j < segs.size(); j++) {
                        if (used[j] || j == i) continue;
                        Segment cand = segs.get(j);
                        if (SINGLE_SERIES_LETTER.matcher(cand.text().trim()).matches()
                                && Math.abs(cand.y() - s.y()) <= 65.0
                                && Math.abs(cand.centerX() - s.centerX()) <= 95.0) {
                            fp.series = cand.text().trim().toUpperCase(Locale.ROOT);
                            used[j] = true;
                            break;
                        }
                    }
                }
            } else if (SINGLE_SERIES_LETTER.matcher(t).matches() && s.fontSize() >= 18.0 && s.y() < pageH * 0.35) {
                fp.series = t.toUpperCase(Locale.ROOT);
                used[i] = true;
                fp.fieldsExtracted++;
            }
        }

        // 6. Time, Max Marks, Invigilator (above instructions)
        for (int i = 0; i < segs.size(); i++) {
            if (used[i]) continue;
            Segment s = segs.get(i);
            if (s.y() >= instStartY) continue;
            String t = s.text().trim();
            if (TIME_HI.matcher(t).find() && t.length() <= 45) {
                if (fp.timeHi.isBlank()) {
                    fp.timeHi = t;
                    used[i] = true;
                    fp.fieldsExtracted++;
                }
            } else if (TIME_EN.matcher(t).find() && t.length() <= 45 && !t.toLowerCase(Locale.ROOT).contains("date")) {
                if (fp.timeEn.isBlank()) {
                    fp.timeEn = t;
                    used[i] = true;
                    fp.fieldsExtracted++;
                }
            } else if (MARKS_HI.matcher(t).find() && t.length() <= 45) {
                if (fp.maxMarksHi.isBlank()) {
                    fp.maxMarksHi = t;
                    used[i] = true;
                    fp.fieldsExtracted++;
                }
            } else if (MARKS_EN.matcher(t).find() && t.length() <= 45 && !t.toLowerCase(Locale.ROOT).contains("equal marks")
                    && !t.toLowerCase(Locale.ROOT).contains("zero")) {
                if (fp.maxMarksEn.isBlank()) {
                    fp.maxMarksEn = t;
                    used[i] = true;
                    fp.fieldsExtracted++;
                }
            } else if (INVIGILATOR_HI.matcher(t).find() && t.length() <= 55) {
                if (fp.invigilatorLabelHi.isBlank()) {
                    fp.invigilatorLabelHi = t;
                    used[i] = true;
                    fp.fieldsExtracted++;
                }
            } else if (INVIGILATOR_EN.matcher(t).find() && t.length() <= 55) {
                if (fp.invigilatorLabelEn.isBlank()) {
                    fp.invigilatorLabelEn = t;
                    used[i] = true;
                    fp.fieldsExtracted++;
                }
            }
        }

        // 7. Candidate heading & fill-in fields (between header and instructions)
        for (int i = 0; i < segs.size(); i++) {
            if (used[i]) continue;
            Segment s = segs.get(i);
            if (s.y() >= instStartY) continue;
            String t = s.text().trim();
            if (CANDIDATE_HEADING_EN.matcher(t).find() || CANDIDATE_HEADING_HI.matcher(t).find()) {
                if (t.contains("/") && containsDevanagari(t)) {
                    String[] parts = t.split("/", 2);
                    fp.candidateHeadingEn = parts[0].trim();
                    fp.candidateHeadingHi = parts[1].trim();
                } else if (containsDevanagari(t)) {
                    fp.candidateHeadingHi = t;
                } else {
                    fp.candidateHeadingEn = t;
                }
                used[i] = true;
                fp.fieldsExtracted++;
            }
        }

        // Match candidate field labels (pair Hindi directly below English when present)
        List<Integer> candHiIndices = new ArrayList<>();
        for (int i = 0; i < segs.size(); i++) {
            if (used[i]) continue;
            Segment s = segs.get(i);
            if (s.y() >= instStartY || s.y() < pageH * 0.2) continue;
            String cleaned = TRAILING_UNDERSCORES.matcher(s.text().trim()).replaceAll("").trim();
            if (cleaned.isEmpty() || cleaned.length() > 65) continue;
            if (CANDIDATE_FIELD_HI_HINT.matcher(cleaned).find() && containsDevanagari(cleaned)) {
                candHiIndices.add(i);
            }
        }
        Set<Integer> matchedHi = new LinkedHashSet<>();
        for (int i = 0; i < segs.size(); i++) {
            if (used[i]) continue;
            Segment s = segs.get(i);
            if (s.y() >= instStartY || s.y() < pageH * 0.2) continue;
            String cleaned = TRAILING_UNDERSCORES.matcher(s.text().trim()).replaceAll("").trim();
            if (cleaned.isEmpty() || cleaned.length() > 65) continue;
            if (CANDIDATE_FIELD_HINT.matcher(cleaned).find()) {
                String labelHi = "";
                for (int hiIdx : candHiIndices) {
                    if (matchedHi.contains(hiIdx) || used[hiIdx]) continue;
                    Segment hs = segs.get(hiIdx);
                    if (hs.y() >= s.y() - 3 && hs.y() <= s.y() + 26 && Math.abs(hs.x() - s.x()) <= 140) {
                        labelHi = TRAILING_UNDERSCORES.matcher(hs.text().trim()).replaceAll("").trim();
                        matchedHi.add(hiIdx);
                        used[hiIdx] = true;
                        break;
                    }
                }
                boolean fullWidth = cleaned.toLowerCase(Locale.ROOT).contains("centre")
                        || cleaned.toLowerCase(Locale.ROOT).contains("center");
                fp.candidateFields.add(new CoverPageDesign.CandidateFieldItem(
                        "cand-" + (fp.candidateFields.size() + 1),
                        cleaned,
                        labelHi,
                        fullWidth
                ));
                used[i] = true;
                fp.fieldsExtracted++;
            }
        }
        // Any remaining standalone Hindi candidate labels
        for (int hiIdx : candHiIndices) {
            if (!used[hiIdx]) {
                String cleaned = TRAILING_UNDERSCORES.matcher(segs.get(hiIdx).text().trim()).replaceAll("").trim();
                fp.candidateFields.add(new CoverPageDesign.CandidateFieldItem(
                        "cand-" + (fp.candidateFields.size() + 1),
                        cleaned,
                        cleaned,
                        false
                ));
                used[hiIdx] = true;
                fp.fieldsExtracted++;
            }
        }

        // 8. Title zone: paper code, examTitle, courseTitle, subjectSubtitle
        List<Integer> titleCandidates = new ArrayList<>();
        double headerMaxY = pageH * 0.40;
        for (int i = 0; i < segs.size(); i++) {
            if (used[i]) continue;
            Segment s = segs.get(i);
            if (s.y() >= Math.min(instStartY, headerMaxY)) continue;
            String t = s.text().trim();
            Matcher labeledCode = PAPER_CODE_LABELED.matcher(t);
            if (labeledCode.find() && fp.paperCode.isBlank()) {
                fp.paperCode = labeledCode.group(1);
                used[i] = true;
                fp.fieldsExtracted++;
                continue;
            }
            if (t.length() <= 140) {
                titleCandidates.add(i);
            }
        }
        List<String> titleLines = new ArrayList<>();
        for (int idx : titleCandidates) {
            String t = segs.get(idx).text().trim();
            if (fp.paperCode.isBlank() && CODE_TOKEN.matcher(t).matches() && t.matches(".*\\d.*") && !t.equals(fp.bookletNumber)) {
                fp.paperCode = t;
                used[idx] = true;
                fp.fieldsExtracted++;
            } else {
                titleLines.add(t);
                used[idx] = true;
            }
        }
        if (!titleLines.isEmpty()) {
            fp.examTitle = titleLines.get(0);
            fp.fieldsExtracted++;
        }
        if (titleLines.size() >= 2) {
            fp.courseTitle = titleLines.get(1);
            fp.fieldsExtracted++;
        }
        if (titleLines.size() >= 3) {
            fp.subjectSubtitle = titleLines.get(2);
            fp.fieldsExtracted++;
        }
        for (int extra = 3; extra < titleLines.size(); extra++) {
            fp.customBlocks.add(new CoverPageDesign.CustomTextBlock(
                    "front-hdr-" + (extra - 2),
                    "Header Line " + (extra + 1),
                    titleLines.get(extra),
                    "center",
                    11.0,
                    true
            ));
        }

        // 9. Instructions zone (y >= instStartY)
        List<Segment> instSegments = new ArrayList<>();
        for (int i = 0; i < segs.size(); i++) {
            if (used[i]) continue;
            if (segs.get(i).y() >= instStartY) {
                instSegments.add(segs.get(i));
                used[i] = true;
            }
        }
        InstructionParseResult instParsed = parseInstructionsRegion(instSegments, pageW, bilingual);
        fp.instructions.addAll(instParsed.items);
        fp.fieldsExtracted += instParsed.items.size();
        for (int i = 0; i < instParsed.leftover.size(); i++) {
            Segment ls = instParsed.leftover.get(i);
            fp.customBlocks.add(new CoverPageDesign.CustomTextBlock(
                    "front-extra-" + (i + 1),
                    "Imported Text " + (i + 1),
                    ls.text(),
                    normalizeAlign(ls.align()),
                    clampFontSize(ls.fontSize()),
                    ls.bold()
            ));
        }

        // 10. Preserve any remaining unmapped segments before instStartY
        int extraCounter = fp.customBlocks.size() + 1;
        for (int i = 0; i < segs.size(); i++) {
            if (used[i]) continue;
            Segment s = segs.get(i);
            fp.customBlocks.add(new CoverPageDesign.CustomTextBlock(
                    "front-blk-" + extraCounter,
                    "Imported Block " + extraCounter,
                    s.text(),
                    normalizeAlign(s.align()),
                    clampFontSize(s.fontSize()),
                    s.bold()
            ));
            extraCounter++;
        }

        return fp;
    }

    private BackParsed parseBackPage(ExtractedPage page, boolean bilingual) {
        BackParsed bp = new BackParsed();
        bp.showQrCode = page.hasQrLikeGraphic();
        bp.showOmrExample = page.hasOmrBubbles();

        List<Segment> segs = page.segments().stream()
                .filter(s -> !s.text().isBlank() && !UNDERLINE_ONLY.matcher(s.text()).matches())
                .sorted(Comparator.comparingDouble(Segment::y).thenComparingDouble(Segment::x))
                .toList();

        boolean[] used = new boolean[segs.size()];
        double pageW = page.width() > 0 ? page.width() : 595.0;

        for (int i = 0; i < segs.size(); i++) {
            if (segs.get(i).watermarkLike()) {
                bp.showWatermark = true;
                used[i] = true;
            }
        }

        // Detect instructions title if present on back
        for (int i = 0; i < segs.size(); i++) {
            if (used[i]) continue;
            String t = segs.get(i).text().trim();
            if (INSTRUCTIONS_TITLE_EN.matcher(t).matches()) {
                bp.instructionsTitleEn = t;
                used[i] = true;
                bp.fieldsExtracted++;
            } else if (INSTRUCTIONS_TITLE_HI.matcher(t).matches()) {
                bp.instructionsTitleHi = t;
                used[i] = true;
                bp.fieldsExtracted++;
            }
        }

        // Detect OMR Example block vertical bounds
        double omrStartY = Double.MAX_VALUE;
        double omrEndY = -1;
        for (int i = 0; i < segs.size(); i++) {
            if (used[i]) continue;
            Segment s = segs.get(i);
            String t = s.text().trim();
            if (OMR_EXAMPLE_TITLE_EN.matcher(t).matches()) {
                bp.showOmrExample = true;
                bp.omrExampleTitleEn = t;
                omrStartY = Math.min(omrStartY, s.y());
                omrEndY = Math.max(omrEndY, s.y());
                used[i] = true;
                bp.fieldsExtracted++;
            } else if (OMR_EXAMPLE_TITLE_HI.matcher(t).matches()) {
                bp.showOmrExample = true;
                bp.omrExampleTitleHi = t;
                omrStartY = Math.min(omrStartY, s.y());
                omrEndY = Math.max(omrEndY, s.y());
                used[i] = true;
                bp.fieldsExtracted++;
            } else if (OMR_QUESTION_SUB_EN.matcher(t).matches() || OMR_QUESTION_SUB_HI.matcher(t).matches()
                    || OMR_ROW_PATTERN.matcher(t).matches() || BUBBLE_ONLY.matcher(t).matches()
                    || t.matches("(?i)^(?:q\\.?\\s*[1-3]|प्रश्न\\s*[1-3])$")
                    || SINGLE_SERIES_LETTER.matcher(t).matches()) {
                bp.showOmrExample = true;
                omrStartY = Math.min(omrStartY, s.y());
                omrEndY = Math.max(omrEndY, s.y());
                used[i] = true;
            }
        }

        // Detect OMR warning note (immediately below OMR diagram or matching OMR keywords)
        for (int i = 0; i < segs.size(); i++) {
            if (used[i]) continue;
            Segment s = segs.get(i);
            String t = s.text().trim();
            if (NUMBERED_ITEM.matcher(t).matches()) continue;
            boolean nearOmr = bp.showOmrExample && omrEndY > 0 && s.y() >= omrEndY - 5 && s.y() <= omrEndY + 90;
            if (OMR_NOTE_HI.matcher(t).find() || (nearOmr && s.hasDevanagari())) {
                bp.omrExampleNoteHi = appendLine(bp.omrExampleNoteHi, t);
                omrEndY = Math.max(omrEndY, s.y());
                used[i] = true;
                bp.fieldsExtracted++;
            } else if (OMR_NOTE_EN.matcher(t).find() || (nearOmr && !s.hasDevanagari())) {
                bp.omrExampleNoteEn = appendLine(bp.omrExampleNoteEn, t);
                omrEndY = Math.max(omrEndY, s.y());
                used[i] = true;
                bp.fieldsExtracted++;
            }
        }

        List<Segment> before = new ArrayList<>();
        List<Segment> after = new ArrayList<>();
        for (int i = 0; i < segs.size(); i++) {
            if (used[i]) continue;
            Segment s = segs.get(i);
            if (bp.showOmrExample && omrStartY < Double.MAX_VALUE && s.y() > omrStartY) {
                after.add(s);
            } else {
                before.add(s);
            }
        }

        InstructionParseResult beforeRes = parseInstructionsRegion(before, pageW, bilingual);
        bp.instructionsBeforeExample.addAll(beforeRes.items);
        bp.fieldsExtracted += beforeRes.items.size();

        InstructionParseResult afterRes = parseInstructionsRegion(after, pageW, bilingual);
        bp.instructionsAfterExample.addAll(afterRes.items);
        bp.fieldsExtracted += afterRes.items.size();

        List<Segment> leftover = new ArrayList<>();
        leftover.addAll(beforeRes.leftover);
        leftover.addAll(afterRes.leftover);
        for (int i = 0; i < leftover.size(); i++) {
            Segment ls = leftover.get(i);
            bp.customBlocks.add(new CoverPageDesign.CustomTextBlock(
                    "back-blk-" + (i + 1),
                    "Imported Block " + (i + 1),
                    ls.text(),
                    normalizeAlign(ls.align()),
                    clampFontSize(ls.fontSize()),
                    ls.bold()
            ));
        }

        return bp;
    }

    private record InstructionParseResult(List<CoverPageDesign.InstructionItem> items, List<Segment> leftover) {
    }

    private InstructionParseResult parseInstructionsRegion(List<Segment> segs, double pageW, boolean bilingual) {
        if (segs.isEmpty()) {
            return new InstructionParseResult(List.of(), List.of());
        }
        List<Segment> leftCol = new ArrayList<>();
        List<Segment> rightCol = new ArrayList<>();

        double midX = pageW * 0.48;
        boolean hasRightColumn = segs.stream().anyMatch(s -> s.x() >= midX - 10);
        if (bilingual && hasRightColumn) {
            for (Segment s : segs) {
                if (s.x() >= midX - 10 || (s.hasDevanagari() && s.centerX() >= pageW * 0.45)) {
                    rightCol.add(s);
                } else {
                    leftCol.add(s);
                }
            }
        } else if (bilingual) {
            // Single-column bilingual: split strictly by script
            for (Segment s : segs) {
                if (s.hasDevanagari()) {
                    rightCol.add(s);
                } else {
                    leftCol.add(s);
                }
            }
        } else {
            leftCol.addAll(segs);
        }

        ColItems enParsed = parseNumberedColumn(leftCol);
        ColItems hiParsed = parseNumberedColumn(rightCol);

        Map<String, String> enByNum = new LinkedHashMap<>();
        Map<String, String> hiByNum = new LinkedHashMap<>();
        Set<String> orderedKeys = new LinkedHashSet<>();

        for (NumberedEntry e : enParsed.entries) {
            orderedKeys.add(e.number);
            enByNum.merge(e.number, e.text, (a, b) -> a + " " + b);
        }
        for (NumberedEntry h : hiParsed.entries) {
            orderedKeys.add(h.number);
            hiByNum.merge(h.number, h.text, (a, b) -> a + " " + b);
        }

        List<CoverPageDesign.InstructionItem> items = new ArrayList<>();
        for (String key : orderedKeys) {
            items.add(new CoverPageDesign.InstructionItem(
                    key,
                    enByNum.getOrDefault(key, ""),
                    hiByNum.getOrDefault(key, "")
            ));
        }

        List<Segment> leftover = new ArrayList<>();
        leftover.addAll(enParsed.unnumbered);
        leftover.addAll(hiParsed.unnumbered);
        return new InstructionParseResult(items, leftover);
    }

    private record NumberedEntry(String number, String text) {
    }

    private record ColItems(List<NumberedEntry> entries, List<Segment> unnumbered) {
    }

    private ColItems parseNumberedColumn(List<Segment> colSegs) {
        colSegs.sort(Comparator.comparingDouble(Segment::y).thenComparingDouble(Segment::x));
        List<NumberedEntry> entries = new ArrayList<>();
        List<Segment> unnumbered = new ArrayList<>();
        String curNum = null;
        StringBuilder curText = new StringBuilder();

        for (Segment s : colSegs) {
            String t = s.text().trim();
            if (t.isEmpty()) continue;
            Matcher m = NUMBERED_ITEM.matcher(t);
            if (m.matches()) {
                if (curNum != null) {
                    entries.add(new NumberedEntry(curNum, cleanSpaces(curText.toString())));
                }
                curNum = m.group(1) != null ? m.group(1) : m.group(2);
                curText = new StringBuilder(m.group(3));
            } else if (curNum != null) {
                curText.append(' ').append(t);
            } else {
                unnumbered.add(s);
            }
        }
        if (curNum != null) {
            entries.add(new NumberedEntry(curNum, cleanSpaces(curText.toString())));
        }
        return new ColItems(entries, unnumbered);
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private static boolean isLikelyBackBeforeFront(ExtractedPage first, ExtractedPage second) {
        return (looksLikeBackCover(first) && !looksLikeBackCover(second))
                || (!looksLikeFrontCover(first) && looksLikeFrontCover(second));
    }

    private static boolean looksLikeFrontCover(ExtractedPage page) {
        int score = 0;
        for (Segment s : page.segments()) {
            String t = s.text();
            if (BOOKLET_NO_LABEL.matcher(t).find() || SERIES_LABEL.matcher(t).find()) score += 2;
            if (CANDIDATE_HEADING_EN.matcher(t).find() || CANDIDATE_FIELD_HINT.matcher(t).find()) score += 2;
            if (TIME_EN.matcher(t).find() || MARKS_EN.matcher(t).find() || INVIGILATOR_EN.matcher(t).find()) score += 1;
        }
        return score >= 3;
    }

    private static boolean looksLikeBackCover(ExtractedPage page) {
        if (page.hasOmrBubbles()) return true;
        for (Segment s : page.segments()) {
            String t = s.text().trim();
            if (OMR_EXAMPLE_TITLE_EN.matcher(t).matches() || OMR_EXAMPLE_TITLE_HI.matcher(t).matches()
                    || OMR_NOTE_EN.matcher(t).find() || OMR_NOTE_HI.matcher(t).find()
                    || OMR_ROW_PATTERN.matcher(t).matches()) {
                return true;
            }
        }
        // Starts directly with instruction #4 or higher and lacks front cover markers
        boolean hasHighNumber = page.segments().stream()
                .map(s -> NUMBERED_ITEM.matcher(s.text().trim()))
                .filter(Matcher::matches)
                .map(m -> Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(2)))
                .anyMatch(n -> n >= 4);
        return hasHighNumber && !looksLikeFrontCover(page);
    }

    private static boolean detectOmrBubbles(List<Segment> segs) {
        int omrHints = 0;
        for (Segment s : segs) {
            String t = s.text().trim();
            if (OMR_EXAMPLE_TITLE_EN.matcher(t).matches() || OMR_EXAMPLE_TITLE_HI.matcher(t).matches()
                    || OMR_ROW_PATTERN.matcher(t).matches() || BUBBLE_ONLY.matcher(t).matches()
                    || OMR_NOTE_EN.matcher(t).find() || OMR_NOTE_HI.matcher(t).find()) {
                omrHints++;
            }
        }
        return omrHints >= 2;
    }

    private static boolean pageHasDevanagari(ExtractedPage page) {
        return page.segments().stream().anyMatch(Segment::hasDevanagari);
    }

    static boolean containsDevanagari(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '\u0900' && c <= '\u097F') {
                return true;
            }
        }
        return false;
    }

    private static boolean startsWithPdfMagic(byte[] bytes) {
        return bytes.length >= 5
                && bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F' && bytes[4] == '-';
    }

    private static boolean startsWithZipMagic(byte[] bytes) {
        return bytes.length >= 4 && bytes[0] == 'P' && bytes[1] == 'K' && bytes[2] == 3 && bytes[3] == 4;
    }

    private static Map<String, byte[]> unzip(byte[] zipBytes) throws IOException {
        Map<String, byte[]> files = new TreeMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    files.put(entry.getName(), zis.readAllBytes());
                }
            }
        }
        return files;
    }

    private static String attr(String attrs, String name) {
        if (attrs == null) return null;
        Matcher m = XML_ATTR.matcher(attrs);
        while (m.find()) {
            if (m.group(1).equals(name)) {
                return unescapeXml(m.group(2));
            }
        }
        return null;
    }

    private static String unescapeXml(String s) {
        if (s == null || s.isEmpty()) return "";
        String out = s
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")
                .replace("&amp;", "&");
        Matcher numM = Pattern.compile("&#(\\d+);").matcher(out);
        StringBuilder sb = new StringBuilder();
        while (numM.find()) {
            try {
                int cp = Integer.parseInt(numM.group(1));
                numM.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(cp))));
            } catch (IllegalArgumentException ignored) {
                numM.appendReplacement(sb, Matcher.quoteReplacement(numM.group(0)));
            }
        }
        numM.appendTail(sb);
        return sb.toString();
    }

    private static double parseDouble(String raw, double fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        try {
            return Double.parseDouble(raw.trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static String cleanSpaces(String s) {
        return s == null ? "" : s.replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
    }

    private static String appendLine(String existing, String line) {
        if (existing == null || existing.isBlank()) return line;
        return existing + " " + line;
    }

    private static String normalizeAlign(String align) {
        if (align == null) return "left";
        return switch (align.toLowerCase(Locale.ROOT)) {
            case "center" -> "center";
            case "right" -> "right";
            default -> "left";
        };
    }

    private static double clampFontSize(double fs) {
        if (fs <= 0) return 10.0;
        return Math.round(Math.min(28.0, Math.max(7.0, fs)) * 10.0) / 10.0;
    }
}
