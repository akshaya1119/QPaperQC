package com.qpaperqc.backend.application.extraction;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScriptLanguageCheckTest {

    private static QuestionRow q(String number, String language, String layout, String text, int page, String ref) {
        return new QuestionRow(number, language, text, List.of("a", "b"), List.of(), null, page, null, null, ref, layout, "LEFT");
    }

    @Test
    void relabelsSingleQuestionsByScriptAndFlagsMixedScriptPages() {
        List<QuestionRow> rows = List.of(
                q("79", "HINDI", "SINGLE", "قدیم ماہرین فلکیات کس کی بنیاد پر پیشین گوئیاں کرتے تھے", 31, null),
                q("76", "ENGLISH", "SINGLE", "What was the importance of astronomy?", 31, null),   // translated by mistake
                q("61", "SANSKRIT", "SINGLE", "'भवत्' शब्दस्य चतुर्थी विभक्तौ एकवचने रूपम् अस्ति", 25, null),
                q("1", "HINDI", "PAIRED", "This column was printed in English by mistake", 3, null));

        ScriptLanguageCheck.Result result = ScriptLanguageCheck.apply(rows);

        assertEquals(List.of("URDU", "ENGLISH", "SANSKRIT", "HINDI"),
                result.rows().stream().map(QuestionRow::language).toList()); // pairs never relabelled
        assertEquals(1, result.notes().size());
        assertTrue(result.notes().get(0).startsWith("Page 31:"), result.notes().toString());
    }

    /** What is saved: the AI's label, plus the script's language when they disagree — Paper QC asks a person. */
    @Test
    void suggestsTheScriptsLanguageWithoutChangingTheLabel() {
        QuestionRow urduLabelledHindi = q("79", "HINDI", "SINGLE", "قدیم ماہرین فلکیات کس کی بنیاد پر", 31, null);
        assertEquals("URDU", ScriptLanguageCheck.suggestedLanguage(urduLabelledHindi));
        assertEquals("HINDI", urduLabelledHindi.language());
        assertEquals(null, ScriptLanguageCheck.suggestedLanguage(q("61", "SANSKRIT", "SINGLE", "भवत् शब्दस्य रूपम्", 25, null)));
        assertEquals(null, ScriptLanguageCheck.suggestedLanguage(q("1", "HINDI", "PAIRED", "Printed in English", 3, null)));
        assertEquals(null, ScriptLanguageCheck.suggestedLanguage(q("5", "ENGLISH", "SINGLE", "What is astronomy?", 3, null)));
    }

    @Test
    void singleLanguagePassageTakesItsQuestionsLanguage() {
        List<QuestionRow> rows = List.of(q("80", "URDU", "SINGLE", "اقتباس کے مطابق علم نفسیات", 31, "c4:G1"));
        List<QuestionGroupRow> groups = List.of(new QuestionGroupRow("c4:G1", "PASSAGE", "HINDI", null, "علم نفسیات", 31, null));

        assertEquals("URDU", ScriptLanguageCheck.alignGroups(groups, rows).get(0).language());
    }
}
