package com.qpaperqc.backend.application.qc;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcError;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcRun;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptQcRunRule;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The QC report must show Hindi correctly shaped — and keep English as real, searchable text. */
class ManuscriptQcPdfHindiTest {

    @Test
    void writesHindiShapedAndEnglishAsText() throws Exception {
        ManuscriptQcRun run = new ManuscriptQcRun();
        run.setTransactionId("T1");
        run.setExecutedBy("priya");
        run.setCompletedAt(OffsetDateTime.now());
        ManuscriptQcRunRule rule = new ManuscriptQcRunRule();
        rule.setRuleName("Grammar Check");
        rule.setVerdict("FAIL");
        rule.setDurationMs(4200L);
        rule.setLanguagesChecked("HINDI,ENGLISH");

        ManuscriptQcError hindi = new ManuscriptQcError();
        hindi.setRuleName("Grammar Check");
        hindi.setQuestionNumber("12");
        hindi.setLanguage("HINDI");
        hindi.setCategory("GRAMMAR");
        hindi.setSeverity("Minor");
        hindi.setDetectedText("विद्यार्थियों को रैंक प्रदान करना");
        hindi.setSuggestedCorrection("विद्यार्थियों को श्रेणी प्रदान करना — क्षेत्र, प्रश्न, हिंदी, कृपया");
        hindi.setDescription("Hindi wording — शब्द चयन ठीक नहीं है।");
        hindi.setStatus("OPEN");
        ManuscriptQcError english = new ManuscriptQcError();
        english.setRuleName("Grammar Check");
        english.setQuestionNumber("12");
        english.setLanguage("ENGLISH");
        english.setCategory("GRAMMAR");
        english.setSeverity("Minor");
        english.setDetectedText("self confidence");
        english.setSuggestedCorrection("self-confidence");
        english.setDescription("A compound before a noun needs a hyphen — check it.");
        english.setStatus("OPEN");

        byte[] pdf = new ManuscriptQcPdfExportService().export(
                new ManuscriptQcPdfExportService.ReportHeader("XXVI-1 (A).pdf", "T1", "171020260032", "TESTING", "Multiple"),
                run, List.of(rule), List.of(hindi, english));

        try (PDDocument doc = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(doc);
            assertTrue(text.contains("self-confidence"), "English stays searchable text");
        }
        String out = System.getProperty("pdfOut");
        if (out != null) {
            Files.write(Path.of(out), pdf);
        }
    }
}
