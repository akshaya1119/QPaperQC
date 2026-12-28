package com.qpaperqc.backend.application.idml;

import com.qpaperqc.backend.application.idml.CoverPageVariableResolver.AdaptResult;
import com.qpaperqc.backend.application.idml.CoverPageVariableResolver.CatchVariables;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoverPageVariableResolverTest {

    @Test
    void replacesExplicitCatchTokensAndPreservesSeriesExportTokens() {
        CoverPageDesign base = CoverPageDesign.defaultBooklet("{{PAPER_CODE}}", "{{PROGRAM}} - {{SESSION}}", "({{SUBJECT}})");
        CoverPageDesign withTokens = new CoverPageDesign(
                base.bilingual(), base.showQrCode(), "{{PAPER_CODE}}", base.bookletNumberLabel(), "{{BOOKLET_NO}}",
                base.showWatermark(), "{{PROGRAM}} {{EXAM_TYPE}}", "{{GROUP}}", "({{SUBJECT}})",
                base.seriesLabel(), "A", base.availableSeries(),
                "{{TIME_EN}}", "{{TIME_HI}}", base.maxMarksEn(), base.maxMarksHi(),
                base.invigilatorLabelEn(), base.invigilatorLabelHi(), base.candidateHeadingEn(), base.candidateHeadingHi(),
                base.candidateFields(), base.frontInstructionsTitleEn(), base.frontInstructionsTitleHi(),
                List.of(new CoverPageDesign.InstructionItem(
                        "1",
                        "Paper {{PAPER_CODE}} ({{SUBJECT}}) has {{TOTAL_QUESTIONS}} questions. Series {{SERIES}} ({{HEADER}}).",
                        "विषय {{SUBJECT}} में {{TOTAL_QUESTIONS}} प्रश्न हैं। सीरीज {{SERIES}}।"
                )),
                base.frontFooterNoteEn(), base.frontFooterNoteHi(), base.frontCustomBlocks(),
                base.backShowQrCode(), base.backInstructionsTitleEn(), base.backInstructionsTitleHi(),
                base.backInstructionsBeforeExample(), base.showOmrExample(), base.omrExampleTitleEn(),
                base.omrExampleTitleHi(), base.omrExampleNoteEn(), base.omrExampleNoteHi(),
                base.backInstructionsAfterExample(), base.backCustomBlocks(), Map.of()
        );

        CatchVariables target = new CatchVariables(
                "TXN-99", "280509", "physics.pdf", "Science Faculty", "BSC-4",
                "B.Sc. IV Semester", "Physics", "End Sem", "2026-27", 180, 75, "BILINGUAL"
        );

        AdaptResult res = CoverPageVariableResolver.adaptForCatch(withTokens, null, target);
        CoverPageDesign out = res.design();
        assertEquals("280509", out.paperCode());
        assertEquals("B.Sc. IV Semester End Sem", out.examTitle());
        assertEquals("Science Faculty", out.courseTitle());
        assertEquals("(Physics)", out.subjectSubtitle());
        assertEquals("Time : 3 Hours", out.timeEn());
        assertEquals("समय : 3 घण्टे", out.timeHi());
        assertEquals("{{BOOKLET_NO}}", out.bookletNumber());
        assertEquals("Paper 280509 (Physics) has 75 questions. Series {{SERIES}} ({{HEADER}}).",
                out.frontInstructions().get(0).en());
        assertEquals("विषय Physics में 75 प्रश्न हैं। सीरीज {{SERIES}}।",
                out.frontInstructions().get(0).hi());
        assertFalse(res.changes().isEmpty());
    }

    @Test
    void swapsConcreteValuesWhenImportingFromAnotherCatch() {
        CoverPageDesign sourceDesign = CoverPageDesign.defaultBooklet(
                "280101",
                "B.Sc. II Semester Regular",
                "(First Aid and Health)"
        );
        CatchVariables source = new CatchVariables(
                "TXN-1", "280101", "first_aid.pdf", "Co-Curricular", "BSC-2",
                "B.Sc. II Semester", "First Aid and Health", "Regular", "2025-26",
                120, 100, "BILINGUAL"
        );
        CatchVariables target = new CatchVariables(
                "TXN-2", "280205", "botany.pdf", "Life Sciences", "BSC-4",
                "B.Sc. IV Semester", "Botany", "Supplementary", "2026-27",
                180, 75, "BILINGUAL"
        );

        AdaptResult res = CoverPageVariableResolver.adaptForCatch(sourceDesign, source, target);
        CoverPageDesign out = res.design();

        assertEquals("280205", out.paperCode());
        assertEquals("B.Sc. IV Semester Supplementary", out.examTitle());
        assertEquals("(Botany)", out.subjectSubtitle());
        assertEquals("Time : 3 Hours", out.timeEn());
        assertEquals("समय : 3 घण्टे", out.timeHi());

        String inst2En = out.frontInstructions().stream()
                .filter(i -> i.number().equals("2"))
                .findFirst().orElseThrow().en();
        assertTrue(inst2En.contains("75 questions"));
        assertFalse(inst2En.contains("100 questions"));

        String inst2Hi = out.frontInstructions().stream()
                .filter(i -> i.number().equals("2"))
                .findFirst().orElseThrow().hi();
        assertTrue(inst2Hi.contains("75 प्रश्न"));
        assertTrue(res.changes().stream().anyMatch(c -> c.field().equals("Paper Code") && c.newValue().equals("280205")));
        assertTrue(res.changes().stream().anyMatch(c -> c.field().equals("Subject") && c.newValue().equals("(Botany)")));
    }
}
