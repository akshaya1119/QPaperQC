package com.qpaperqc.backend.application.idml;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;

/** English text in Minion Pro, Hindi/Marathi in Adobe Devanagari. */
class IdmlFontsTest {

    private final IdmlTemplateGenerator generator = new IdmlTemplateGenerator(new IdmlSignatureService("test-signing-key"));

    @Test
    void englishStylesUseMinionProAndHindiStylesKeepAdobeDevanagari() throws IOException {
        Map<String, String> files = unzip(generator.generate(List.of(new IdmlTemplateGenerator.Question("1", "Ozone is",
                        List.of("O₃", "O₂"), "ओज़ोन है", List.of("O₃", "O₂"), false)),
                IdmlTemplateGenerator.Language.BILINGUAL, IdmlTemplateGenerator.RowFormat.TWO_ROW, 4, 0, "t", "x.pdf"));
        String styles = files.get("Resources/Styles.xml");
        assertThat(fontOf(styles, "number")).isEqualTo("Minion Pro");
        assertThat(fontOf(styles, "English")).isEqualTo("Minion Pro");
        assertThat(fontOf(styles, "Number Hindi")).isEqualTo("Adobe Devanagari");
        assertThat(fontOf(styles, "Option Hindi Style")).isEqualTo("Adobe Devanagari");
    }

    /** A single-language paper picks the styles by script — Hindi questions get the Hindi styles. */
    @Test
    void singleLanguageQuestionsGetTheirScriptsStyles() throws IOException {
        Map<String, String> files = unzip(generator.generate(List.of(
                        new IdmlTemplateGenerator.Question("1", "What is ozone?", List.of("O₃", "O₂"), null, null, false),
                        new IdmlTemplateGenerator.Question("1", "ओज़ोन क्या है?", List.of("O₃", "O₂"), null, null, false)),
                IdmlTemplateGenerator.Language.SINGLE, IdmlTemplateGenerator.RowFormat.ONE_ROW, 4, 0, "t", "x.pdf"));
        String english = storyWith(files, "What is ozone?");
        String hindi = storyWith(files, "ओज़ोन क्या है?");
        assertThat(english).contains("ParagraphStyle/number\"").contains("ParagraphStyle/English\"");
        assertThat(hindi).contains("ParagraphStyle/Number Hindi\"").contains("ParagraphStyle/Option Hindi Style\"");
    }

    @Test
    void englishHeadingsAreSetInMinionPro() throws IOException {
        Map<String, String> files = unzip(generator.generate(List.of(new IdmlTemplateGenerator.Question("1", "Q",
                        List.of("A", "B"), "प्र", List.of("क", "ख"), false)),
                IdmlTemplateGenerator.Language.BILINGUAL, IdmlTemplateGenerator.RowFormat.TWO_ROW, 4, 0, "t", "x.pdf",
                List.of(new IdmlTemplateGenerator.GroupHeading("Read the passage", "गद्यांश पढ़िए"))));
        String story = storyWith(files, "Read the passage");
        Matcher english = Pattern.compile("<Content>Read the passage</Content>").matcher(story);
        assertThat(english.find()).isTrue();
        String before = story.substring(0, english.start());
        assertThat(before.substring(before.lastIndexOf("<CharacterStyleRange"))).contains("<AppliedFont type=\"string\">Minion Pro</AppliedFont>");
        String hindiRange = story.substring(story.lastIndexOf("<CharacterStyleRange", story.indexOf("गद्यांश पढ़िए")), story.indexOf("गद्यांश पढ़िए"));
        assertThat(hindiRange).doesNotContain("Minion Pro");
    }

    private static String fontOf(String styles, String style) {
        Matcher m = Pattern.compile("<ParagraphStyle Self=\"ParagraphStyle/" + Pattern.quote(style)
                + "\"(?:(?!</ParagraphStyle>).)*?<AppliedFont type=\"string\">([^<]*)<", Pattern.DOTALL).matcher(styles);
        return m.find() ? m.group(1) : null;
    }

    private static String storyWith(Map<String, String> files, String text) {
        return files.entrySet().stream().filter(e -> e.getKey().startsWith("Stories/") && e.getValue().contains(text))
                .map(Map.Entry::getValue).findFirst().orElseThrow();
    }

    private static Map<String, String> unzip(byte[] zip) throws IOException {
        Map<String, String> files = new LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                files.put(entry.getName(), new String(zis.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return files;
    }
}
