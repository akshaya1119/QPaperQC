package com.qpaperqc.backend.application.idml;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdmlCoverPageBuilderTest {

    @Test
    void generatedIdmlIncludesFrontAndBackCoversAndReaderSkipsThem() throws Exception {
        IdmlTemplateGenerator generator = new IdmlTemplateGenerator(new IdmlSignatureService("test-key"));
        CoverPageDesign design = CoverPageDesign.defaultBooklet("280101", "B.Sc. II Sem Exam", "(First Aid)");
        CoverPageDesignService.ResolvedCoverPages covers = new CoverPageDesignService.ResolvedCoverPages(true, true, design);

        List<IdmlTemplateGenerator.Question> questions = List.of(
                new IdmlTemplateGenerator.Question("1", "Capital of India?",
                        List.of("Delhi", "Mumbai", "Kolkata", "Chennai"), null, null, false)
        );

        byte[] idml = generator.generate(
                questions,
                IdmlTemplateGenerator.Language.SINGLE,
                IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN,
                List.of(1),
                0,
                "TXN-1",
                "paper.pdf",
                null,
                IdmlFormat.standard(12),
                List.of(80.0),
                null,
                null,
                covers
        );

        Map<String, String> entries = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(idml))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entries.put(entry.getName(), new String(zis.readAllBytes(), StandardCharsets.UTF_8));
            }
        }

        // Front cover + 1 content page + back cover = 3 pages
        IdmlPackageReader.ParsedPackage parsed = new IdmlPackageReader().parse(idml);
        assertEquals(3, parsed.actualPageCount());
        assertEquals(1, parsed.questions().size());
        assertEquals("1", parsed.questions().get(0).questionNumber());
        assertEquals(1, parsed.contentPages().size());
        assertEquals(1, parsed.contentPages().get(0).pageIndex()); // content sits between front (0) and back (2)

        String allStories = entries.entrySet().stream()
                .filter(e -> e.getKey().startsWith("Stories/Story_cvr"))
                .map(Map.Entry::getValue)
                .reduce("", String::concat);
        assertTrue(allStories.contains("280101"));
        assertTrue(allStories.contains("Question Booklet Series"));
        assertTrue(allStories.contains("INSTRUCTIONS TO THE CANDIDATE"));
        assertFalse(allStories.isBlank());
    }

    @Test
    void coversAreCountedInsideTargetPagesNotAddedOnTop() throws Exception {
        IdmlTemplateGenerator generator = new IdmlTemplateGenerator(new IdmlSignatureService("test-key"));
        CoverPageDesign design = CoverPageDesign.defaultBooklet("280101", "B.Sc. II Sem Exam", "(First Aid)");
        List<IdmlTemplateGenerator.Question> questions = List.of(
                new IdmlTemplateGenerator.Question("1", "Q1?", List.of("A", "B", "C", "D"), null, null, false),
                new IdmlTemplateGenerator.Question("2", "Q2?", List.of("A", "B", "C", "D"), null, null, false)
        );

        // 2 content + 4 spare = 6 target pages. With both covers:
        // Page 1 = Front Cover, Page 2 = Empty, Page 3-4 = Content, Page 5 = Rough Work, Page 6 = Back Cover.
        byte[] bothCovers = generator.generate(
                questions, IdmlTemplateGenerator.Language.SINGLE, IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN, List.of(1, 1), 4,
                "TXN-32", "paper.pdf", null, IdmlFormat.standard(12), List.of(80.0, 80.0), null, null,
                new CoverPageDesignService.ResolvedCoverPages(true, true, design)
        );
        IdmlPackageReader.ParsedPackage parsedBoth = new IdmlPackageReader().parse(bothCovers);
        assertEquals(6, parsedBoth.actualPageCount());
        assertEquals(List.of(2, 3), parsedBoth.contentPages().stream().map(IdmlPackageReader.ContentPage::pageIndex).toList());

        // With front cover only:
        // Page 1 = Front Cover, Page 2 = Empty, Page 3-4 = Content, Page 5-6 = Rough Work.
        byte[] frontOnly = generator.generate(
                questions, IdmlTemplateGenerator.Language.SINGLE, IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN, List.of(1, 1), 4,
                "TXN-32", "paper.pdf", null, IdmlFormat.standard(12), List.of(80.0, 80.0), null, null,
                new CoverPageDesignService.ResolvedCoverPages(true, false, design)
        );
        IdmlPackageReader.ParsedPackage parsedFront = new IdmlPackageReader().parse(frontOnly);
        assertEquals(6, parsedFront.actualPageCount());
        assertEquals(List.of(2, 3), parsedFront.contentPages().stream().map(IdmlPackageReader.ContentPage::pageIndex).toList());
    }

    @Test
    void multiPageCoversEnforceStrictCountAndFlowOverflowToNextDefinedPage() throws Exception {
        IdmlTemplateGenerator generator = new IdmlTemplateGenerator(new IdmlSignatureService("test-key"));
        CoverPageDesign base = CoverPageDesign.defaultBooklet("280101", "B.Sc. II Sem Exam", "(First Aid)");

        // Put many long instructions on Front Cover 1 so they overflow onto Front Cover 2
        List<CoverPageDesign.InstructionItem> many = new java.util.ArrayList<>();
        for (int i = 1; i <= 20; i++) {
            many.add(new CoverPageDesign.InstructionItem(
                    String.valueOf(i),
                    "This is a detailed general instruction number " + i + " for the examination booklet that spans multiple lines to test automatic overflow onto Front Cover 2.",
                    "यह परीक्षा पुस्तिका के लिए विस्तृत सामान्य निर्देश संख्या " + i + " है।"));
        }

        CoverPageItem f1 = CoverPageItem.fromFrontLegacy(base, "front-1", "Front Cover 1");
        f1 = new CoverPageItem(
                f1.id(), f1.label(), f1.kind(), f1.showQrCode(), f1.showWatermark(), f1.showHeader(), f1.showCandidateBox(), false,
                f1.paperCode(), f1.bookletNumberLabel(), f1.bookletNumber(), f1.examTitle(), f1.courseTitle(), f1.subjectSubtitle(), f1.seriesLabel(),
                f1.timeEn(), f1.timeHi(), f1.maxMarksEn(), f1.maxMarksHi(), f1.invigilatorLabelEn(), f1.invigilatorLabelHi(),
                f1.candidateHeadingEn(), f1.candidateHeadingHi(), f1.candidateFields(),
                f1.instructionsTitleEn(), f1.instructionsTitleHi(), many,
                "", "", "", "", List.of(), f1.footerNoteEn(), f1.footerNoteHi(), List.of(), "");
        CoverPageItem f2 = CoverPageItem.blankPage("front-2", "Front Cover 2", "");
        CoverPageItem b1 = CoverPageItem.blankPage("back-1", "Back Cover 1", "FOR ROUGH WORK ONLY");
        CoverPageItem b2 = CoverPageItem.fromBackLegacy(base, "back-2", "Back Cover 2");

        CoverPageDesign multi = new CoverPageDesign(
                true, true, base.paperCode(), base.bookletNumberLabel(), base.bookletNumber(), true,
                base.examTitle(), base.courseTitle(), base.subjectSubtitle(), base.seriesLabel(), "A", base.availableSeries(),
                base.timeEn(), base.timeHi(), base.maxMarksEn(), base.maxMarksHi(),
                base.invigilatorLabelEn(), base.invigilatorLabelHi(), base.candidateHeadingEn(), base.candidateHeadingHi(),
                base.candidateFields(), base.frontInstructionsTitleEn(), base.frontInstructionsTitleHi(), many,
                base.frontFooterNoteEn(), base.frontFooterNoteHi(), List.of(),
                true, base.backInstructionsTitleEn(), base.backInstructionsTitleHi(), base.backInstructionsBeforeExample(),
                true, base.omrExampleTitleEn(), base.omrExampleTitleHi(), base.omrExampleNoteEn(), base.omrExampleNoteHi(),
                base.backInstructionsAfterExample(), List.of(), Map.of(),
                2, 2, List.of(f1, f2), List.of(b1, b2)
        );

        List<IdmlTemplateGenerator.Question> questions = List.of(
                new IdmlTemplateGenerator.Question("1", "Q1?", List.of("A", "B", "C", "D"), null, null, false),
                new IdmlTemplateGenerator.Question("2", "Q2?", List.of("A", "B", "C", "D"), null, null, false)
        );

        // 2 front + 2 content + 2 back = STRICTLY 6 pages (never 7 or 8 despite overflow!)
        byte[] idml = generator.generate(
                questions, IdmlTemplateGenerator.Language.SINGLE, IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN, List.of(1, 1), 4,
                "TXN-MULTI", "paper.pdf", null, IdmlFormat.standard(12), List.of(80.0, 80.0), null, null,
                new CoverPageDesignService.ResolvedCoverPages(true, true, multi)
        );

        IdmlPackageReader.ParsedPackage parsed = new IdmlPackageReader().parse(idml);
        assertEquals(6, parsed.actualPageCount());
        assertEquals(List.of(2, 3), parsed.contentPages().stream().map(IdmlPackageReader.ContentPage::pageIndex).toList());

        // Confirm overflowing instruction #20 flowed onto Page 2 (Front Cover 2) rather than being dropped
        Map<String, String> entries = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(idml))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entries.put(entry.getName(), new String(zis.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        String allCvrStories = entries.entrySet().stream()
                .filter(e -> e.getKey().startsWith("Stories/Story_cvr"))
                .map(Map.Entry::getValue)
                .reduce("", String::concat);
        assertTrue(allCvrStories.contains("instruction number 20"));
    }
}
