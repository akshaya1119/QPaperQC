package com.qpaperqc.backend.application.idml;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentBatch;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentQuestionGroup;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class IdmlExportHeadingsTest {

    @Test
    void headingGoesOnTheFirstQuestionOfEachGroupInEachLanguage() {
        MasterContentBatch batch = new MasterContentBatch();
        int seq = 0;
        for (String n : List.of("1", "2", "3", "4")) {
            for (String lang : List.of("ENGLISH", "HINDI")) {
                MasterContentQuestion q = new MasterContentQuestion();
                q.setQuestionNumber(n);
                q.setLanguage(lang);
                q.setSequenceIndex(seq++);
                q.setGroupNumber(n.equals("1") ? null : n.equals("4") ? 2 : 1);
                batch.addQuestion(q);
            }
        }
        batch.addGroup(group(1, "ENGLISH", MasterContentQuestionGroup.KIND_PASSAGE, "Read the passage (Q. 2 to 3)", "Line one\nLine two"));
        batch.addGroup(group(1, "HINDI", MasterContentQuestionGroup.KIND_PASSAGE, "गद्यांश पढ़िए", "पंक्ति एक"));
        batch.addGroup(group(2, "ENGLISH", MasterContentQuestionGroup.KIND_FIGURE, "Study the figure", "ignored"));

        List<IdmlTemplateGenerator.Question> questions = List.of(q("1"), q("2"), q("3"), q("4"));
        List<IdmlTemplateGenerator.GroupHeading> headings = IdmlExportService.buildHeadings(batch, questions);

        assertNull(headings.get(0));
        assertEquals("Read the passage (Q. 2 to 3)\nLine one\nLine two", headings.get(1).english());
        assertEquals("गद्यांश पढ़िए\nपंक्ति एक", headings.get(1).other());
        assertNull(headings.get(2), "only the group's first question carries the heading");
        assertEquals("Study the figure", headings.get(3).english(), "a figure prints only its instruction");
        assertEquals("Study the figure", headings.get(3).other(), "no Hindi copy: falls back to the copy there is");
    }

    private static MasterContentQuestionGroup group(int number, String language, String kind, String heading, String text) {
        MasterContentQuestionGroup g = new MasterContentQuestionGroup();
        g.setGroupNumber(number);
        g.setLanguage(language);
        g.setKind(kind);
        g.setHeading(heading);
        g.setPassageText(text);
        return g;
    }

    private static IdmlTemplateGenerator.Question q(String n) {
        return new IdmlTemplateGenerator.Question(n, "s", List.of(), "s", List.of(), false);
    }
}
