package com.qpaperqc.backend.application.idml;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.JumblingRunCopy;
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

class JumblingCoverPagesTest {

    @Test
    void forSeriesAdaptsPlaceholdersReferencesAndOverrides() {
        CoverPageDesign base = CoverPageDesign.defaultBooklet("280101", "B.Sc. Exam {{SERIES}}", "(First Aid)");
        CoverPageDesign withSeriesText = new CoverPageDesign(
                base.bilingual(), base.showQrCode(), base.paperCode(), base.bookletNumberLabel(), base.bookletNumber(),
                base.showWatermark(), base.examTitle(), base.courseTitle(), base.subjectSubtitle(), base.seriesLabel(),
                "A", base.availableSeries(), base.timeEn(), base.timeHi(), base.maxMarksEn(), base.maxMarksHi(),
                base.invigilatorLabelEn(), base.invigilatorLabelHi(), base.candidateHeadingEn(), base.candidateHeadingHi(),
                base.candidateFields(), base.frontInstructionsTitleEn(), base.frontInstructionsTitleHi(),
                List.of(
                        new CoverPageDesign.InstructionItem("1",
                                "This is Series A. Check booklet code {{SERIES}} ({{HEADER}}).",
                                "यह सीरीज A है। कोड {{SERIES}} जांचें।")
                ),
                "Footer {{FOOTER}}", base.frontFooterNoteHi(), base.frontCustomBlocks(),
                base.backShowQrCode(), base.backInstructionsTitleEn(), base.backInstructionsTitleHi(),
                base.backInstructionsBeforeExample(), base.showOmrExample(), base.omrExampleTitleEn(),
                base.omrExampleTitleHi(), base.omrExampleNoteEn(), base.omrExampleNoteHi(),
                base.backInstructionsAfterExample(), base.backCustomBlocks(),
                Map.of("C", new CoverPageDesign.SeriesOverrides(
                        "300001",
                        List.of(new CoverPageDesign.InstructionItem("1", "Special instruction for Set C only.", "सेट C विशेष निर्देश।")),
                        null, null, null, null
                ))
        );

        CoverPageDesign seriesB = withSeriesText.forSeries("B", "HDR-B", "FTR-B");
        assertEquals("B", seriesB.series());
        assertEquals("B.Sc. Exam B", seriesB.examTitle());
        assertEquals("This is Series B. Check booklet code B (HDR-B).", seriesB.frontInstructions().get(0).en());
        assertEquals("यह सीरीज B है। कोड B जांचें।", seriesB.frontInstructions().get(0).hi());
        assertEquals("Footer FTR-B", seriesB.frontFooterNoteEn());

        CoverPageDesign seriesC = withSeriesText.forSeries("C", "", "");
        assertEquals("C", seriesC.series());
        assertEquals("300001", seriesC.bookletNumber());
        assertEquals("Special instruction for Set C only.", seriesC.frontInstructions().get(0).en());
        assertEquals("सेट C विशेष निर्देश।", seriesC.frontInstructions().get(0).hi());
    }

    @Test
    void jumblingAssemblyWrapsDonorWithSeriesSpecificCoversAndReplacesExistingCovers() throws Exception {
        IdmlTemplateGenerator generator = new IdmlTemplateGenerator(new IdmlSignatureService("test-key"));
        List<IdmlTemplateGenerator.Question> questions = List.of(
                new IdmlTemplateGenerator.Question("1", "Capital of India?",
                        List.of("Delhi", "Mumbai", "Kolkata", "Chennai"), null, null, false),
                new IdmlTemplateGenerator.Question("2", "Capital of France?",
                        List.of("Paris", "Lyon", "Nice", "Marseille"), null, null, false)
        );
        byte[] donorNoCovers = generator.generate(
                questions,
                IdmlTemplateGenerator.Language.SINGLE,
                IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN,
                List.of(2),
                0,
                "TXN-J",
                "paper.pdf",
                null,
                IdmlFormat.standard(12),
                List.of(80.0, 80.0),
                null,
                null,
                null
        );

        JumblingRunCopy copy = new JumblingRunCopy();
        copy.setCopyIndex(2);
        copy.setPageOrder(List.of(1));
        copy.setQuestionOrder(List.of("2", "1"));

        CoverPageDesign base = CoverPageDesign.defaultBooklet("280101", "B.Sc. Exam", "(First Aid)");
        CoverPageDesign adaptedB = base.forSeries("B", "", "");
        CoverPageDesignService.ResolvedCoverPages coversB =
                new CoverPageDesignService.ResolvedCoverPages(true, true, adaptedB);

        JumblingIdmlAssemblyService assembly = new JumblingIdmlAssemblyService();
        byte[] jumbledWithAddedCovers = assembly.assemble(donorNoCovers, copy, 0, 0, coversB);

        IdmlPackageReader.ParsedPackage parsedAdded = new IdmlPackageReader().parse(jumbledWithAddedCovers);
        assertEquals(3, parsedAdded.actualPageCount()); // front + 1 content + back
        assertEquals(2, parsedAdded.questions().size());
        assertEquals(1, parsedAdded.contentPages().size());
        assertEquals(1, parsedAdded.contentPages().get(0).pageIndex());

        String dmAdded = unzip(jumbledWithAddedCovers).get("designmap.xml");
        assertTrue(dmAdded.contains("Length=\"3\""));
        assertTrue(dmAdded.contains("cvr"));

        // Now start with a donor that already has 1 front + 1 back cover and replace with Series C.
        byte[] donorWithCovers = generator.generate(
                questions,
                IdmlTemplateGenerator.Language.SINGLE,
                IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN,
                List.of(2),
                0,
                "TXN-J",
                "paper.pdf",
                null,
                IdmlFormat.standard(12),
                List.of(80.0, 80.0),
                null,
                null,
                new CoverPageDesignService.ResolvedCoverPages(true, true, base)
        );
        byte[] jumbledReplacedC = assembly.assemble(
                donorWithCovers,
                copy,
                1,
                1,
                new CoverPageDesignService.ResolvedCoverPages(true, true, base.forSeries("C", "", ""))
        );
        IdmlPackageReader.ParsedPackage parsedReplaced = new IdmlPackageReader().parse(jumbledReplacedC);
        assertEquals(3, parsedReplaced.actualPageCount()); // replaced, NOT duplicated
        String storiesC = unzip(jumbledReplacedC).entrySet().stream()
                .filter(e -> e.getKey().startsWith("Stories/Story_cvr"))
                .map(Map.Entry::getValue)
                .reduce("", String::concat);
        assertTrue(storiesC.contains("<Content>C</Content>"));
        assertFalse(storiesC.isBlank());
    }

    @Test
    void applyCoverPagesUpdatesOldExportedBatchInPlaceWithoutDuplicates() throws Exception {
        IdmlTemplateGenerator generator = new IdmlTemplateGenerator(new IdmlSignatureService("test-key"));
        List<IdmlTemplateGenerator.Question> questions = List.of(
                new IdmlTemplateGenerator.Question("1", "Q1?", List.of("A", "B", "C", "D"), null, null, false),
                new IdmlTemplateGenerator.Question("2", "Q2?", List.of("A", "B", "C", "D"), null, null, false)
        );
        // Simulate an OLD 6-page exported IDML (2 front rough + 2 content + 2 back rough, NO covers)
        byte[] oldExport = generator.generate(
                questions, IdmlTemplateGenerator.Language.SINGLE, IdmlTemplateGenerator.RowFormat.ONE_ROW,
                IdmlTemplateGenerator.Columns.ONE_COLUMN, List.of(1, 1), 4,
                "TXN-OLD", "paper.pdf", null, IdmlFormat.standard(12), List.of(80.0, 80.0), null, null, null
        );
        assertEquals(6, new IdmlPackageReader().parse(oldExport).actualPageCount());

        JumblingIdmlAssemblyService assembly = new JumblingIdmlAssemblyService();
        CoverPageDesign design = CoverPageDesign.defaultBooklet("280101", "B.Sc. Exam", "(First Aid)");
        CoverPageDesignService.ResolvedCoverPages covers = new CoverPageDesignService.ResolvedCoverPages(true, true, design);

        // First apply for Series B on download: 6 pages exact!
        byte[] withB = assembly.applyCoverPages(oldExport, "B", "", "", 2, covers);
        IdmlPackageReader.ParsedPackage parsedB = new IdmlPackageReader().parse(withB);
        assertEquals(6, parsedB.actualPageCount());
        assertEquals(List.of(2, 3), parsedB.contentPages().stream().map(IdmlPackageReader.ContentPage::pageIndex).toList());
        String storiesB = unzip(withB).entrySet().stream()
                .filter(e -> e.getKey().startsWith("Stories/Story_cvr"))
                .map(Map.Entry::getValue)
                .reduce("", String::concat);
        assertTrue(storiesB.contains("<Content>B</Content>"));
        assertTrue(storiesB.contains("100001"));

        // Re-apply for Series D (simulating user editing cover & re-downloading): still 6 pages exact!
        byte[] withD = assembly.applyCoverPages(withB, "D", "", "", 4, covers);
        IdmlPackageReader.ParsedPackage parsedD = new IdmlPackageReader().parse(withD);
        assertEquals(6, parsedD.actualPageCount());
        assertEquals(List.of(2, 3), parsedD.contentPages().stream().map(IdmlPackageReader.ContentPage::pageIndex).toList());
        List<String> seriesStoriesD = unzip(withD).entrySet().stream()
                .filter(e -> e.getKey().startsWith("Stories/Story_cvr"))
                .map(Map.Entry::getValue)
                .filter(s -> s.contains("PointSize=\"26\""))
                .toList();
        assertEquals(1, seriesStoriesD.size());
        assertTrue(seriesStoriesD.get(0).contains("<Content>D</Content>"));
        assertFalse(seriesStoriesD.get(0).contains("<Content>B</Content>"));
    }

    private static Map<String, String> unzip(byte[] bytes) throws Exception {
        Map<String, String> entries = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                entries.put(entry.getName(), new String(zis.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return entries;
    }
}
