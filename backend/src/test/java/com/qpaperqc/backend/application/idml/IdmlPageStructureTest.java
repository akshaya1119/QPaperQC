package com.qpaperqc.backend.application.idml;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/** The import reads pages as the file stands: which questions are on which page, whether it went
 * through InDesign, and any question split across pages. */
class IdmlPageStructureTest {

    private final IdmlTemplateGenerator generator = new IdmlTemplateGenerator(new IdmlSignatureService("test-signing-key"));
    private final IdmlPackageReader reader = new IdmlPackageReader();

    @Test
    void pagesAndTheirQuestionsAreRead_andOurOwnExportIsNotFromInDesign() throws IOException {
        byte[] idml = generator.generate(questions(5), IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, List.of(3, 2), 1, "txn", "Sample.pdf", null, 12, null);

        IdmlPackageReader.ParsedPackage parsed = reader.parse(idml);

        assertThat(parsed.contentPages()).extracting(IdmlPackageReader.ContentPage::questionNumbers)
                .containsExactly(List.of("1", "2", "3"), List.of("4", "5"));
        assertThat(parsed.contentPages()).extracting(IdmlPackageReader.ContentPage::pageIndex).containsExactly(0, 1);
        assertThat(parsed.exportedFromInDesign()).isFalse();
        assertThat(parsed.splitQuestions()).isEmpty();
    }

    @Test
    void singleLanguagePagesFollowTheBoxesOnEachPage() throws IOException {
        byte[] idml = generator.generate(questions(5), IdmlTemplateGenerator.Language.SINGLE,
                IdmlTemplateGenerator.RowFormat.ONE_ROW, List.of(2, 3), 0, "txn", "Sample.pdf", null, 12,
                List.of(100.0, 100.0, 100.0, 100.0, 100.0));

        IdmlPackageReader.ParsedPackage parsed = reader.parse(idml);

        assertThat(parsed.contentPages()).extracting(IdmlPackageReader.ContentPage::questionNumbers)
                .containsExactly(List.of("1", "2"), List.of("3", "4", "5"));
        // three 100 pt boxes 10 pt apart: 320 pt from the first box's top to the last box's bottom
        assertThat(parsed.contentPages().get(1).filledHeight()).isEqualTo(320.0);
    }

    /** A reviewer dragged Q4's question text back onto page 1, leaving its options at the top of page 2. */
    @Test
    void optionsLeftOnTheNextPageAreASplitQuestion() throws IOException {
        byte[] idml = generator.generate(questions(5), IdmlTemplateGenerator.Language.BILINGUAL,
                IdmlTemplateGenerator.RowFormat.TWO_ROW, List.of(3, 2), 0, "txn", "Sample.pdf", null, 12, null);
        Map<String, byte[]> files = unzip(idml);
        for (Map.Entry<String, byte[]> e : files.entrySet()) {
            String xml = new String(e.getValue(), StandardCharsets.UTF_8);
            if (e.getKey().startsWith("Stories/") && xml.contains("Sample stem 4")) {
                // drop page 2's first row (Q4's question text): the table now starts with Q4's options
                xml = xml.replaceAll("(?s)<Cell [^>]*Name=\"[01]:0\"[^>]*>.*?</Cell>\\s*", "");
                e.setValue(xml.getBytes(StandardCharsets.UTF_8));
            }
        }

        IdmlPackageReader.ParsedPackage parsed = reader.parse(zip(files));

        assertThat(parsed.splitQuestions()).contains("3");
    }

    private static List<IdmlTemplateGenerator.Question> questions(int count) {
        List<IdmlTemplateGenerator.Question> list = new java.util.ArrayList<>();
        for (int i = 1; i <= count; i++) {
            list.add(new IdmlTemplateGenerator.Question(String.valueOf(i), "Sample stem " + i,
                    List.of("Option A", "Option B", "Option C", "Option D"), "नमूना प्रश्न " + i,
                    List.of("विकल्प A", "विकल्प B", "विकल्प C", "विकल्प D"), false));
        }
        return list;
    }

    private static Map<String, byte[]> unzip(byte[] zip) throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                files.put(entry.getName(), zis.readAllBytes());
            }
        }
        return files;
    }

    private static byte[] zip(Map<String, byte[]> files) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> e : files.entrySet()) {
                zos.putNextEntry(new ZipEntry(e.getKey()));
                zos.write(e.getValue());
                zos.closeEntry();
            }
        }
        return bytes.toByteArray();
    }
}
