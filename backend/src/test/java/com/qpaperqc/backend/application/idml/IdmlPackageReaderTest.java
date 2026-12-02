package com.qpaperqc.backend.application.idml;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Round-trips {@link IdmlTemplateGenerator}'s own output straight back through {@link
 * IdmlPackageReader}. This validates question-number recovery, row-grouping, and the
 * "no real image yet" case — it CANNOT validate real {@code SingleRowHeight}/embedded-image
 * extraction, since a freshly generated file has never been laid out by InDesign (no
 * SingleRowHeight is written until InDesign saves it) and its image placeholders are, by design,
 * still empty. That needs an actual InDesign-corrected file, same caveat as the export side.
 */
class IdmlPackageReaderTest {

    private final IdmlTemplateGenerator generator =
            new IdmlTemplateGenerator(new IdmlSignatureService("test-signing-key"));
    private final IdmlPackageReader reader = new IdmlPackageReader();

    @Test
    void bilingualTwoRow_recoversQuestionNumbersAndNoImagesYet() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(
                question("01", false), question("02", true), question("03", false), question("04", true));

        byte[] idml = generator.generate(questions, IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, 4, 0, "txn-1", "Sample Manuscript.pdf");

        IdmlPackageReader.ParsedPackage parsed = reader.parse(idml);

        assertEquals(1, parsed.actualPageCount());
        assertEquals(4, parsed.questions().size());

        Map<String, IdmlPackageReader.ParsedQuestion> byNumber = parsed.questions().stream()
                .collect(Collectors.toMap(IdmlPackageReader.ParsedQuestion::questionNumber, q -> q));
        assertEquals(Set.of("01", "02", "03", "04"), byNumber.keySet());

        // Freshly generated placeholders have no <Image> child yet.
        for (IdmlPackageReader.ParsedQuestion q : parsed.questions()) {
            assertFalse(q.hasRealImage(), q.questionNumber() + " should have no real image yet");
        }
    }

    @Test
    void singleLanguage_recoversQuestionNumbersAcrossPages() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(
                question("01", false), question("02", false), question("03", false),
                question("04", false), question("05", false));

        byte[] idml = generator.generate(questions, IdmlTemplateGenerator.Language.SINGLE,
                IdmlTemplateGenerator.RowFormat.ONE_ROW, 3, 1, "txn-2", "Sample Manuscript.pdf");

        IdmlPackageReader.ParsedPackage parsed = reader.parse(idml);

        assertEquals(3, parsed.actualPageCount()); // 2 content pages + 1 rough-work page
        assertEquals(5, parsed.questions().size());

        Map<String, IdmlPackageReader.ParsedQuestion> byNumber = parsed.questions().stream()
                .collect(Collectors.toMap(IdmlPackageReader.ParsedQuestion::questionNumber, q -> q));
        assertEquals(Set.of("01", "02", "03", "04", "05"), byNumber.keySet());

        // AutoSizingType="HeightOnly" frames have a real starting box even before InDesign
        // relayouts them, so height should be > 0 (unlike Table rows, which have none yet).
        for (IdmlPackageReader.ParsedQuestion q : parsed.questions()) {
            assertTrue(q.renderedHeightPoints() > 0, q.questionNumber() + " should have a nonzero starting frame height");
        }
    }

    @Test
    void oneRowFormatWithImage_stillGetsADedicatedImageRow() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(question("01", true));

        byte[] idml = generator.generate(questions, IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.ONE_ROW, 4, 0, "txn-3", "Sample Manuscript.pdf");

        IdmlPackageReader.ParsedPackage parsed = reader.parse(idml);
        assertEquals(1, parsed.questions().size());
        assertEquals("01", parsed.questions().get(0).questionNumber());
        assertFalse(parsed.questions().get(0).hasRealImage());
    }

    /** Simulates a human placing an image in InDesign but NOT embedding it — the generator never
     * produces this state itself (its placeholder is always empty), so this test hand-injects a
     * real-shaped &lt;Image&gt;/&lt;Link&gt; block (no &lt;Contents&gt; CDATA, matching a linked-not-embedded
     * image) into the generated placeholder Rectangle, then verifies detection and later
     * resolution against a separately "uploaded" file with a matching name. */
    @Test
    void placedButNotEmbeddedImage_isDetectedAndThenResolvedByUploadedFilename() throws IOException {
        byte[] idml = generator.generate(List.of(question("01", true)), IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, 4, 0, "txn-4", "Sample Manuscript.pdf");

        byte[] modified = injectLinkedImage(idml, "diagram-01.png");

        IdmlPackageReader.ParsedPackage parsed = reader.parse(modified);
        assertEquals(1, parsed.questions().size());
        IdmlPackageReader.ParsedQuestion question = parsed.questions().get(0);
        assertTrue(question.hasRealImage());
        assertTrue(question.imagePlacedButNotEmbedded());
        assertEquals("diagram-01.png", question.linkedFilename());
        assertNull(question.embeddedImageBytes());

        // Now resolve it via a matching uploaded "linked image" file, same as IdmlImportService does.
        byte[] uploadedBytes = "fake-png-bytes".getBytes(StandardCharsets.UTF_8);
        IdmlPackageReader.ParsedQuestion resolved = question.withResolvedImage(uploadedBytes, ".png");
        assertFalse(resolved.imagePlacedButNotEmbedded());
        assertArrayEquals(uploadedBytes, resolved.embeddedImageBytes());
        assertEquals(".png", resolved.embeddedImageExtension());
    }

    /** Injects a minimal, real-shaped &lt;Image&gt;/&lt;Link&gt; block with no &lt;Contents&gt; into the
     * first empty placeholder Rectangle found in any Story — mirrors how a real, linked-not-embedded
     * placed image looks in IDML (LinkResourceURI present, StoredState≠Embedded, no base64 payload). */
    @Test
    void pageCount_survivesARenamedSplitOrMissingSection() throws IOException {
        List<IdmlTemplateGenerator.Question> questions = List.of(
                question("01", false), question("02", false), question("03", false), question("04", false),
                question("05", false), question("06", false));
        byte[] idml = generator.generate(questions, IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, 4, 0, "txn-sec", "Sample.pdf");
        int pages = reader.parse(idml).actualPageCount();
        assertEquals(2, pages);

        // InDesign re-saved the file under a new section id.
        assertEquals(pages, reader.parse(rewriteDesignmap(idml, d -> d.replace("<Section Self=\"ub5\"", "<Section Self=\"u1a2\""))).actualPageCount());
        // A typesetter split the pages into two numbering sections (1 page + the rest).
        assertEquals(pages, reader.parse(rewriteDesignmap(idml, d -> d.replaceFirst(
                "(<Section Self=\"ub5\"[^>]*?)Length=\"(\\d+)\"([^>]*/?>)",
                "$1Length=\"1\"$3<Section Self=\"u9f\" Length=\"" + (pages - 1) + "\" Name=\"\" />"))).actualPageCount());
        // No section at all: pages are counted on the spreads.
        assertEquals(pages, reader.parse(rewriteDesignmap(idml, d -> d.replaceAll("<Section Self=\"[^\"]*\"[^>]*/>", ""))).actualPageCount());
    }

    @Test
    void facingPages_twoPagesOnASpread_isRefusedWithWhatToChange() throws IOException {
        byte[] idml = generator.generate(List.of(question("01", false), question("02", false)),
                IdmlTemplateGenerator.Language.BILINGUAL, IdmlTemplateGenerator.RowFormat.TWO_ROW, 4, 0, "txn-fp", "Sample.pdf");
        Map<String, byte[]> files = new java.util.LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(idml))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                files.put(entry.getName(), zis.readAllBytes());
            }
        }
        String spreadName = files.keySet().stream().filter(n -> n.startsWith("Spreads/")).findFirst().orElseThrow();
        String spread = new String(files.get(spreadName), StandardCharsets.UTF_8);
        files.put(spreadName, spread.replaceFirst("<Page Self=\"", "<Page Self=\"uExtra\" Name=\"x\" /><Page Self=\"")
                .getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> entry : files.entrySet()) {
                zos.putNextEntry(new ZipEntry(entry.getKey()));
                zos.write(entry.getValue());
                zos.closeEntry();
            }
        }
        IllegalArgumentException refused = org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> reader.parse(out.toByteArray()));
        assertTrue(refused.getMessage().contains("Facing Pages"));
    }

    private static byte[] rewriteDesignmap(byte[] idmlBytes, java.util.function.UnaryOperator<String> change) throws IOException {
        Map<String, byte[]> files = new java.util.LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(idmlBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                files.put(entry.getName(), zis.readAllBytes());
            }
        }
        files.put("designmap.xml", change.apply(new String(files.get("designmap.xml"), StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> entry : files.entrySet()) {
                zos.putNextEntry(new ZipEntry(entry.getKey()));
                zos.write(entry.getValue());
                zos.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static byte[] injectLinkedImage(byte[] idmlBytes, String filename) throws IOException {
        Map<String, byte[]> files = new HashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(idmlBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                files.put(entry.getName(), zis.readAllBytes());
            }
        }

        for (Map.Entry<String, byte[]> entry : files.entrySet()) {
            if (!entry.getKey().startsWith("Stories/Story_")) {
                continue;
            }
            String xml = new String(entry.getValue(), StandardCharsets.UTF_8);
            int rectangleClose = xml.indexOf("</Rectangle>");
            if (xml.contains("ContentType=\"GraphicType\"") && rectangleClose >= 0) {
                String imageBlock = "<Image Self=\"imgTest1\"><Link Self=\"lnkTest1\" LinkResourceURI=\"file:C:/Users/human/Pictures/"
                        + filename + "\" StoredState=\"Normal\" /></Image>";
                String updated = xml.substring(0, rectangleClose) + imageBlock + xml.substring(rectangleClose);
                files.put(entry.getKey(), updated.getBytes(StandardCharsets.UTF_8));
                break;
            }
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> entry : files.entrySet()) {
                zos.putNextEntry(new ZipEntry(entry.getKey()));
                zos.write(entry.getValue());
                zos.closeEntry();
            }
        }
        return out.toByteArray();
    }

    @Test
    void generatedFile_carriesAVerifiableProvenanceSignature() throws IOException {
        byte[] idml = generator.generate(List.of(question("01", false)), IdmlTemplateGenerator.Language.SINGLE,
                IdmlTemplateGenerator.RowFormat.ONE_ROW, 4, 0, "txn-5", "Sample Manuscript.pdf");

        IdmlPackageReader.ParsedPackage parsed = reader.parse(idml);
        IdmlPackageReader.ProvenanceMeta provenance = parsed.provenance();

        assertEquals("txn-5", provenance.manuscriptId());
        assertEquals("Sample Manuscript.pdf", provenance.manuscriptName());
        assertTrue(provenance.generatedAt() != null && !provenance.generatedAt().isBlank());
        assertEquals(64, provenance.signature().length(), "HMAC-SHA256 hex digest is 64 chars");

        IdmlSignatureService signatureService = new IdmlSignatureService("test-signing-key");
        assertTrue(signatureService.verify(provenance.manuscriptId(), provenance.manuscriptName(),
                provenance.generatedAt(), provenance.signature()));

        // Tampering with any signed field (or using a different key) must fail verification —
        // this is what IdmlImportService relies on to reject an altered or foreign file.
        assertFalse(signatureService.verify(provenance.manuscriptId(), "A Different Manuscript.pdf",
                provenance.generatedAt(), provenance.signature()));
        assertFalse(new IdmlSignatureService("a-different-key").verify(provenance.manuscriptId(),
                provenance.manuscriptName(), provenance.generatedAt(), provenance.signature()));
    }

    private static IdmlTemplateGenerator.Question question(String number, boolean hasImage) {
        return new IdmlTemplateGenerator.Question(
                number,
                "Sample stem " + number,
                List.of("Option A", "Option B", "Option C", "Option D"),
                "नमूना प्रश्न " + number,
                List.of("विकल्प A", "विकल्प B", "विकल्प C", "विकल्प D"),
                hasImage
        );
    }
}
