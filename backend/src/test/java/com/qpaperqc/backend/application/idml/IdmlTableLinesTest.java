package com.qpaperqc.backend.application.idml;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;

/** The bilingual question table prints no lines — every cell edge and the table border are 0 pt. */
class IdmlTableLinesTest {

    @Test
    void everyCellAndTheTableBorderHaveNoLines() throws IOException {
        byte[] idml = new IdmlTemplateGenerator(new IdmlSignatureService("test-signing-key")).generate(
                List.of(new IdmlTemplateGenerator.Question("1", "Q", List.of("A", "B"), "प्र", List.of("क", "ख"), false),
                        new IdmlTemplateGenerator.Question("2", "Q2", List.of("A", "B"), "प्र2", List.of("क", "ख"), false)),
                IdmlTemplateGenerator.Language.BILINGUAL, IdmlTemplateGenerator.RowFormat.TWO_ROW, 4, 0, "t", "x.pdf",
                java.util.Arrays.asList(new IdmlTemplateGenerator.GroupHeading("Section A", "खंड अ"), null));
        String story = null;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(idml))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                String xml = new String(zip.readAllBytes(), StandardCharsets.UTF_8);
                if (entry.getName().startsWith("Stories/") && xml.contains("<Table ")) {
                    story = xml;
                }
            }
        }
        assertThat(story).isNotNull();
        Matcher table = Pattern.compile("<Table [^>]*>").matcher(story);
        assertThat(table.find()).isTrue();
        assertThat(table.group()).contains("TopBorderStrokeWeight=\"0\"", "BottomBorderStrokeWeight=\"0\"",
                "LeftBorderStrokeWeight=\"0\"", "RightBorderStrokeWeight=\"0\"");
        Matcher cell = Pattern.compile("<Cell [^>]*>").matcher(story);
        int cells = 0;
        while (cell.find()) {
            cells++;
            assertThat(cell.group()).contains("TopEdgeStrokeWeight=\"0\"", "BottomEdgeStrokeWeight=\"0\"",
                    "LeftEdgeStrokeWeight=\"0\"", "RightEdgeStrokeWeight=\"0\"");
            assertThat(cell.group().split("BottomEdgeStrokeWeight", -1)).hasSize(2); // set once, not twice
        }
        assertThat(cells).isEqualTo(12); // 2 questions × (heading + text + options rows) × 2 columns
    }
}
