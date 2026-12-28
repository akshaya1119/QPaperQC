package com.qpaperqc.backend.application.idml;

import com.qpaperqc.backend.application.idml.CoverPageFileImporter.ImportResult;
import com.qpaperqc.backend.application.idml.CoverPageFileImporter.ImportTarget;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoverPageFileImporterTest {

    private final CoverPageFileImporter importer = new CoverPageFileImporter();

    @Test
    void importsQPaperQcGeneratedIdmlRoundTripWithFrontAndBackCovers() throws Exception {
        IdmlTemplateGenerator generator = new IdmlTemplateGenerator(new IdmlSignatureService("test-key"));
        CoverPageDesign original = CoverPageDesign.defaultBooklet("280101", "B.Sc./B.Com. II Semester Examination", "(First Aid and Health)");
        CoverPageDesignService.ResolvedCoverPages covers = new CoverPageDesignService.ResolvedCoverPages(true, true, original);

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
                "TXN-IMP",
                "paper.pdf",
                null,
                IdmlFormat.standard(12),
                List.of(80.0),
                null,
                null,
                covers
        );

        ImportResult res = importer.importFile(idml, "booklet.idml", ImportTarget.AUTO, null);
        assertEquals("IDML", res.sourceType());
        assertEquals(3, res.pageCount());
        assertTrue(res.includeFrontCover());
        assertTrue(res.includeBackCover());
        assertTrue(res.detectedBilingual());

        CoverPageDesign d = res.design();
        assertEquals("280101", d.paperCode());
        assertEquals("100001", d.bookletNumber());
        assertEquals("A", d.series());
        assertEquals("B.Sc./B.Com. II Semester Examination", d.examTitle());
        assertEquals("CO-CURRICULAR COURSE", d.courseTitle());
        assertEquals("(First Aid and Health)", d.subjectSubtitle());
        assertTrue(d.showQrCode());
        assertTrue(d.showWatermark());
        assertTrue(d.showOmrExample());
        assertTrue(d.timeEn().contains("2 Hours"));
        assertTrue(d.maxMarksEn().contains("75"));
        assertFalse(d.frontInstructions().isEmpty());
        assertTrue(d.frontInstructions().stream().anyMatch(i -> i.number().equals("1") && i.en().contains("Do not open")));
        assertTrue(d.frontInstructions().stream().anyMatch(i -> i.number().equals("2") && i.hi().contains("100")));
        assertFalse(d.backInstructionsAfterExample().isEmpty());
        assertTrue(d.backInstructionsAfterExample().stream().anyMatch(i -> i.number().equals("7") && i.en().toLowerCase().contains("negative")));
    }

    @Test
    void importsTwoPagePdfWithStructuredFieldsAndInstructions() throws Exception {
        byte[] pdf = createSamplePdf(false);
        ImportResult res = importer.importFile(pdf, "cover.pdf", ImportTarget.AUTO, null);

        assertEquals("PDF", res.sourceType());
        assertEquals(2, res.pageCount());
        assertTrue(res.includeFrontCover());
        assertTrue(res.includeBackCover());

        CoverPageDesign d = res.design();
        assertEquals("CS-301", d.paperCode());
        assertEquals("500123", d.bookletNumber());
        assertEquals("B", d.series());
        assertTrue(d.examTitle().contains("B.Tech"));
        assertTrue(d.timeEn().contains("3 Hours"));
        assertTrue(d.maxMarksEn().contains("100"));
        assertTrue(d.candidateFields().stream().anyMatch(f -> f.labelEn().toLowerCase().contains("roll no")));
        assertTrue(d.frontInstructions().stream().anyMatch(i -> i.number().equals("1") && i.en().contains("Read carefully")));
        assertTrue(d.showOmrExample());
        assertTrue(d.backInstructionsAfterExample().stream().anyMatch(i -> i.number().equals("5") && i.en().contains("black pen")));
    }

    @Test
    void autoDetectsBackBeforeFrontSpreadOrderInPdf() throws Exception {
        byte[] pdf = createSamplePdf(true);
        ImportResult res = importer.importFile(pdf, "spread.pdf", ImportTarget.AUTO, null);

        assertTrue(res.includeFrontCover());
        assertTrue(res.includeBackCover());
        assertEquals("CS-301", res.design().paperCode());
        assertEquals("B", res.design().series());
        assertTrue(res.warnings().stream().anyMatch(w -> w.toLowerCase().contains("spread order")));
    }

    @Test
    void rejectsPdfWithNoSelectableText() throws Exception {
        byte[] blankPdf;
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage(PDRectangle.A4));
            doc.save(out);
            blankPdf = out.toByteArray();
        }
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> importer.importFile(blankPdf, "scan.pdf", ImportTarget.AUTO, null));
        assertTrue(ex.getMessage().toLowerCase().contains("no selectable text"));
    }

    @Test
    void exactLayoutImportRendersBackdropPngAndMapsFrontBackOrBothStrictly() throws Exception {
        byte[] pdf = createSamplePdf(false); // 2 pages
        CoverPageDesign base = CoverPageDesign.defaultBooklet("111", "Base Exam", "(Base Subject)");

        // Importing 2-page PDF as FRONT with 2 front + 2 back set => Page 1 -> Front 1, Page 2 -> Front 2, Back 1-2 untouched
        ImportResult frontRes = importer.importFile(pdf, "np807.pdf", ImportTarget.FRONT, base, 2, 2, true);
        assertEquals(2, frontRes.design().frontCoverPageCount());
        assertEquals(2, frontRes.design().backCoverPageCount());
        assertEquals(2, frontRes.design().frontPages().size());
        assertEquals(2, frontRes.design().backPages().size());
        CoverPageItem f1 = frontRes.design().frontPages().get(0);
        CoverPageItem f2 = frontRes.design().frontPages().get(1);
        assertTrue(f1.isExactLayout());
        assertTrue(f2.isExactLayout());
        assertTrue(f1.backgroundImageDataUrl().startsWith("data:image/png;base64,"));
        assertTrue(f2.backgroundImageDataUrl().startsWith("data:image/png;base64,"));
        assertTrue(f1.layoutElements().stream().anyMatch(e -> e.text().contains("B.Tech")));
        assertTrue(f2.layoutElements().stream().anyMatch(e -> e.text().contains("Example")));
        assertFalse(frontRes.design().backPages().get(0).isExactLayout());

        // Importing 2-page PDF as BOTH with 2 front + 2 back set => strictly 4 pages total (Front 1 & Back 1 populated)
        ImportResult bothRes = importer.importFile(pdf, "np807.pdf", ImportTarget.BOTH, base, 2, 2, true);
        assertEquals(2, bothRes.design().frontCoverPageCount());
        assertEquals(2, bothRes.design().backCoverPageCount());
        assertTrue(bothRes.design().frontPages().get(0).isExactLayout());
        assertFalse(bothRes.design().frontPages().get(1).isExactLayout());
        assertTrue(bothRes.design().backPages().get(0).isExactLayout());
        assertFalse(bothRes.design().backPages().get(1).isExactLayout());

        // Importing 2-page PDF as BACK => Back 1 & Back 2 populated, Front 1 & Front 2 untouched
        ImportResult backRes = importer.importFile(pdf, "back.pdf", ImportTarget.BACK, base, 2, 2, true);
        assertEquals(2, backRes.design().frontCoverPageCount());
        assertEquals(2, backRes.design().backCoverPageCount());
        assertFalse(backRes.design().frontPages().get(0).isExactLayout());
        assertTrue(backRes.design().backPages().get(0).isExactLayout());
        assertTrue(backRes.design().backPages().get(1).isExactLayout());
    }

    private static byte[] createSamplePdf(boolean backFirst) throws IOException {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (backFirst) {
                writeBackPage(doc);
                writeFrontPage(doc);
            } else {
                writeFrontPage(doc);
                writeBackPage(doc);
            }
            doc.save(out);
            return out.toByteArray();
        }
    }

    private static void writeFrontPage(PDDocument doc) throws IOException {
        PDPage page = new PDPage(PDRectangle.A4);
        doc.addPage(page);
        PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

        try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
            drawText(cs, bold, 9, 410, 790, "Question Booklet Number");
            drawText(cs, bold, 14, 430, 770, "500123");

            drawText(cs, regular, 8, 45, 725, "Question Booklet Series");
            drawText(cs, bold, 28, 78, 690, "B");

            drawText(cs, bold, 12, 230, 730, "Paper Code: CS-301");
            drawText(cs, bold, 14, 185, 705, "B.Tech III Semester Examination");
            drawText(cs, bold, 12, 210, 685, "COMPUTER SCIENCE");
            drawText(cs, bold, 11, 225, 665, "(Data Structures)");

            drawText(cs, bold, 10, 45, 615, "To be filled in by the Candidate");
            drawText(cs, bold, 9, 45, 585, "Roll No. (in figures)");
            drawText(cs, bold, 9, 45, 555, "Name of Exam Centre");

            drawText(cs, bold, 10, 410, 585, "Time : 3 Hours");
            drawText(cs, bold, 10, 410, 560, "Maximum Marks : 100");
            drawText(cs, bold, 9, 410, 515, "Signature of Invigilator");

            drawText(cs, bold, 11, 45, 450, "INSTRUCTIONS TO THE CANDIDATE");
            drawText(cs, regular, 9, 45, 425, "1. Read carefully before answering the questions.");
            drawText(cs, regular, 9, 45, 405, "2. Do not open until instructed.");

            drawText(cs, bold, 9, 200, 90, "Remaining Instructions on last page");
        }
    }

    private static void writeBackPage(PDDocument doc) throws IOException {
        PDPage page = new PDPage(PDRectangle.A4);
        doc.addPage(page);
        PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);

        try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
            drawText(cs, regular, 9, 45, 760, "4. Four options are given as A, B, C and D.");
            drawText(cs, bold, 10, 45, 710, "Example :");
            drawText(cs, regular, 9, 45, 692, "Question :");
            drawText(cs, regular, 9, 45, 675, "Q.1 A B C D");
            drawText(cs, regular, 9, 45, 645, "Illegible answers with cutting or over-writing will be cancelled.");
            drawText(cs, regular, 9, 45, 605, "5. Use only black pen or blue ball point pen.");
        }
    }

    private static void drawText(PDPageContentStream cs, PDType1Font font, float size, float x, float y, String text)
            throws IOException {
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(x, y);
        cs.showText(text);
        cs.endText();
    }
}
