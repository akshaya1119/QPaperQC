package com.qpaperqc.backend.application.idml;

import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.ManuscriptProcessingTransaction;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentBatch;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.MasterContentQuestion;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PageCountMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.entity.PaperConfigMaster;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.IdmlQuestionFormatRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.ManuscriptProcessingTransactionRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.MasterContentBatchRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.PageCountMasterRepository;
import com.qpaperqc.backend.infrastructure.persistence.tenant.repository.PaperConfigMasterRepository;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;

/**
 * End-to-end validation suite covering all compiled Export-to-IDML layout, overflow, spacing,
 * numbering-column alignment, language/column balance, font ratio, and target-page fitting rules
 * across both BILINGUAL and MONOLINGUAL (ONE_COLUMN and TWO_COLUMN) papers.
 */
class IdmlValidationCheckTest {

    private IdmlExportService serviceFor(MasterContentBatch batch, PaperConfigMaster config, PageCountMaster pageCount) {
        MasterContentBatchRepository batchRepo = Mockito.mock(MasterContentBatchRepository.class);
        PaperConfigMasterRepository configRepo = Mockito.mock(PaperConfigMasterRepository.class);
        PageCountMasterRepository pageRepo = Mockito.mock(PageCountMasterRepository.class);
        ManuscriptProcessingTransactionRepository txnRepo = Mockito.mock(ManuscriptProcessingTransactionRepository.class);
        IdmlQuestionFormatRepository qFmtRepo = Mockito.mock(IdmlQuestionFormatRepository.class);

        ManuscriptProcessingTransaction txn = new ManuscriptProcessingTransaction();
        txn.setOriginalFileName("validation-paper.pdf");
        txn.setSectionedPaper(false);

        Mockito.when(batchRepo.findTopByTransactionIdOrderByTransferredAtDesc(batch.getTransactionId()))
                .thenReturn(Optional.of(batch));
        Mockito.when(batchRepo.save(any())).thenAnswer(inv -> inv.getArgument(0));
        Mockito.when(configRepo.findById(config.getPaperConfigId())).thenReturn(Optional.of(config));
        Mockito.when(pageRepo.findByNumberOfQuestionsAndPaperType(config.getNumberOfQuestions(), config.getPaperType()))
                .thenReturn(Optional.of(pageCount));
        Mockito.when(txnRepo.findById(batch.getTransactionId())).thenReturn(Optional.of(txn));
        Mockito.when(qFmtRepo.findByTransactionId(batch.getTransactionId())).thenReturn(List.of());

        IdmlTemplateGenerator generator = new IdmlTemplateGenerator(new IdmlSignatureService("validation-key"));
        CoverPageDesignService coverService = Mockito.mock(CoverPageDesignService.class);
        return new IdmlExportService(batchRepo, configRepo, pageRepo, txnRepo, generator, qFmtRepo, coverService);
    }

    private static MasterContentBatch bilingualBatch(String txnId, UUID paperConfigId, int questionCount, String stemPrefix) {
        MasterContentBatch batch = new MasterContentBatch();
        batch.setTransactionId(txnId);
        batch.setPaperConfigId(paperConfigId);
        batch.setTransferredBy("tester");
        int seq = 0;
        for (int i = 1; i <= questionCount; i++) {
            String qn = String.format("%02d", i);
            MasterContentQuestion en = new MasterContentQuestion();
            en.setSequenceIndex(seq++);
            en.setQuestionNumber(qn);
            en.setLanguage("ENGLISH");
            en.setQuestion(stemPrefix + " #" + i + "?");
            en.setOptions(i == 1
                    ? List.of("1600 AD — Royal Charter granted", "1757 AD", "1857 AD", "1947 AD")
                    : List.of("1600 AD", "1757 AD", "1857 AD", "1947 AD"));
            batch.addQuestion(en);

            MasterContentQuestion hi = new MasterContentQuestion();
            hi.setSequenceIndex(seq++);
            hi.setQuestionNumber(qn);
            hi.setLanguage("HINDI");
            hi.setQuestion("ईस्ट इंडिया कम्पनी चार्टर #" + i + "?");
            hi.setOptions(List.of("1600 ई.", "1757 ई.", "1857 ई.", "1947 ई."));
            batch.addQuestion(hi);
        }
        return batch;
    }

    private static MasterContentBatch bilingualBatch(String txnId, UUID paperConfigId, int questionCount) {
        return bilingualBatch(txnId, paperConfigId, questionCount,
                "In which year was the first Charter Act passed in India");
    }

    private static MasterContentBatch monolingualBatch(String txnId, UUID paperConfigId, int questionCount) {
        MasterContentBatch batch = new MasterContentBatch();
        batch.setTransactionId(txnId);
        batch.setPaperConfigId(paperConfigId);
        batch.setTransferredBy("tester");
        for (int i = 1; i <= questionCount; i++) {
            String qn = String.format("%02d", i);
            MasterContentQuestion en = new MasterContentQuestion();
            en.setSequenceIndex(i - 1);
            en.setQuestionNumber(qn);
            en.setLanguage("ENGLISH");
            en.setQuestion("Select the historical constitutional development statement matching parliamentary records in British India #" + i + ".");
            en.setOptions(List.of(
                    "Regulating Act of 1773 introduced central oversight",
                    "Charter Act of 1833 created Governor-General of India",
                    "Government of India Act 1858 ended Company rule",
                    "Indian Councils Act 1909 introduced separate electorates"
            ));
            batch.addQuestion(en);
        }
        return batch;
    }

    private static PaperConfigMaster paperConfig(UUID id, int questions, String paperType) {
        PaperConfigMaster config = Mockito.spy(new PaperConfigMaster());
        Mockito.when(config.getPaperConfigId()).thenReturn(id);
        config.setNumberOfQuestions(questions);
        config.setNumberOfOptions(4);
        config.setPaperType(paperType);
        return config;
    }

    private static PageCountMaster pageCount(int questions, String paperType, int expectedPages, int perPage) {
        PageCountMaster pcm = new PageCountMaster();
        pcm.setNumberOfQuestions(questions);
        pcm.setPaperType(paperType);
        pcm.setExpectedPages(expectedPages);
        pcm.setQuestionsPerPage(perPage);
        pcm.setTemplateFilePathOneRow("one.idml");
        pcm.setTemplateFilePathTwoRow("two.idml");
        return pcm;
    }

    private static Map<String, String> unzipText(byte[] bytes) throws IOException {
        Map<String, String> out = new LinkedHashMap<>();
        try (ZipInputStream zis = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.getName().endsWith(".xml")) {
                    out.put(entry.getName(), new String(zis.readAllBytes(), StandardCharsets.UTF_8));
                }
            }
        }
        return out;
    }

    @Test
    void bilingualValidationChecksPassAndExportAppliesAllRules() throws IOException {
        UUID configId = UUID.randomUUID();
        MasterContentBatch batch = bilingualBatch("txn-bi", configId, 16);
        PaperConfigMaster config = paperConfig(configId, 16, "BILINGUAL");
        PageCountMaster pcm = pageCount(16, "BILINGUAL", 4, 4);
        IdmlExportService service = serviceFor(batch, config, pcm);

        IdmlExportService.LayoutCheck check = service.checkLayout("txn-bi", "TWO_ROW", 12.0, null, null, 4);

        assertThat(check.contentPages()).isEqualTo(4);
        assertThat(check.expectedPages()).isEqualTo(4);
        assertThat(check.pagesOver()).isZero();
        assertThat(check.overfullPages()).isEmpty();
        assertThat(check.tooTallQuestions()).isEmpty();
        assertThat(check.validationChecks()).hasSize(7);
        assertThat(check.validationChecks()).allSatisfy(item -> assertThat(item.passed()).as(item.code()).isTrue());

        byte[] idml = service.export("txn-bi", "TWO_ROW", 12.0, null, null, 4, "tester");
        Map<String, String> xml = unzipText(idml);
        String stories = xml.entrySet().stream()
                .filter(e -> e.getKey().startsWith("Stories/Story_"))
                .map(Map.Entry::getValue)
                .reduce("", String::concat);
        assertThat(stories).contains("LeftIndent=\"44\" FirstLineIndent=\"-20\"");
        assertThat(stories).contains("PointSize=\"15\""); // 12 pt English -> 15 pt Hindi default
        assertThat(stories).contains("VerticalJustification=\"JustifyAlign\""); // bilingual gap balance
    }

    @Test
    void monolingualTwoColumnValidationChecksPassAndBalanceBothColumns() throws IOException {
        UUID configId = UUID.randomUUID();
        MasterContentBatch batch = monolingualBatch("txn-mono-2c", configId, 24);
        PaperConfigMaster config = paperConfig(configId, 24, "SINGLE");
        PageCountMaster pcm = pageCount(24, "SINGLE", 4, 6);
        IdmlExportService service = serviceFor(batch, config, pcm);

        // Passing null for columns confirms single-language papers default automatically to TWO_COLUMN (1..k left, k+1..n right).
        IdmlExportService.LayoutCheck check = service.checkLayout("txn-mono-2c", null, 12.0, null, null, 4);

        assertThat(check.columns()).isEqualTo("TWO_COLUMN");
        assertThat(check.contentPages()).isEqualTo(4);
        assertThat(check.pagesOver()).isZero();
        assertThat(check.overfullPages()).isEmpty();
        assertThat(check.validationChecks()).hasSize(7);
        assertThat(check.validationChecks()).allSatisfy(item -> assertThat(item.passed()).as(item.code()).isTrue());
        assertThat(check.pageMetrics()).allSatisfy(m -> {
            assertThat(m.overflow()).isZero();
            assertThat(m.utilizationPercent()).isGreaterThan(95.0);
        });

        byte[] idml = service.export("txn-mono-2c", null, 12.0, "TWO_COLUMN", null, 4, "tester");
        Map<String, String> xml = unzipText(idml);
        String stories = xml.entrySet().stream()
                .filter(e -> e.getKey().startsWith("Stories/Story_"))
                .map(Map.Entry::getValue)
                .reduce("", String::concat);
        assertThat(stories).contains("LeftIndent=\"44\" FirstLineIndent=\"-20\"");
        assertThat(stories).contains("<Table "); // two-column table layout per column
    }

    @Test
    void monolingualOneColumnValidationChecksPassAndFitExplicitTargetPages() throws IOException {
        UUID configId = UUID.randomUUID();
        MasterContentBatch batch = monolingualBatch("txn-mono-1c", configId, 14);
        PaperConfigMaster config = paperConfig(configId, 14, "SINGLE");
        PageCountMaster pcm = pageCount(14, "SINGLE", 4, 4);
        IdmlExportService service = serviceFor(batch, config, pcm);

        // Explicitly request fitting 14 one-column questions onto 3 target pages (steps down font size from 12 pt).
        IdmlExportService.LayoutCheck check = service.checkLayout("txn-mono-1c", null, 12.0, "ONE_COLUMN", null, 3);

        assertThat(check.columns()).isEqualTo("ONE_COLUMN");
        assertThat(check.contentPages()).isEqualTo(3);
        assertThat(check.expectedPages()).isEqualTo(3);
        assertThat(check.pagesOver()).isZero();
        assertThat(check.fontSize()).isLessThan(12.0);
        assertThat(check.validationChecks()).hasSize(7);
        assertThat(check.validationChecks()).allSatisfy(item -> assertThat(item.passed()).as(item.code()).isTrue());

        byte[] idml = service.export("txn-mono-1c", null, 12.0, "ONE_COLUMN", null, 3, "tester");
        Map<String, String> xml = unzipText(idml);
        String stories = xml.entrySet().stream()
                .filter(e -> e.getKey().startsWith("Stories/Story_"))
                .map(Map.Entry::getValue)
                .reduce("", String::concat);
        assertThat(stories).contains("LeftIndent=\"44\" FirstLineIndent=\"-20\"");
    }

    @Test
    void bilingualTargetPagesSpreadsOrShrinksFontSizeToFitBudget() {
        UUID configId = UUID.randomUUID();
        // ~48-char stem wraps to 2 lines at 12 pt (needs 5 pages) and 1 line at <= 9.5 pt (fits 4 pages).
        MasterContentBatch batch = bilingualBatch("txn-bi-target", configId, 20,
                "When was the Charter Act passed in India");
        PaperConfigMaster config = paperConfig(configId, 20, "BILINGUAL");
        PageCountMaster pcm = pageCount(20, "BILINGUAL", 6, 4);
        IdmlExportService service = serviceFor(batch, config, pcm);

        // Request tighter 4-page target at starting 12 pt -> auto-scales down to fit in 4 pages with all validations passing.
        IdmlExportService.LayoutCheck tight = service.checkLayout("txn-bi-target", "TWO_ROW", 12.0, null, null, 4);
        assertThat(tight.contentPages()).isEqualTo(4);
        assertThat(tight.pagesOver()).isZero();
        assertThat(tight.fontSize()).isLessThan(12.0);
        assertThat(tight.validationChecks()).allSatisfy(item -> assertThat(item.passed()).as(item.code()).isTrue());

        // Request looser 6-page target -> fits at 12 pt distributed across 6 balanced pages with all validations passing.
        IdmlExportService.LayoutCheck spread = service.checkLayout("txn-bi-target", "TWO_ROW", 12.0, null, null, 6);
        assertThat(spread.contentPages()).isEqualTo(6);
        assertThat(spread.pagesOver()).isZero();
        assertThat(spread.fontSize()).isEqualTo(12.0);
        assertThat(spread.validationChecks()).allSatisfy(item -> assertThat(item.passed()).as(item.code()).isTrue());
    }

    @Test
    void bilingualOneRowValidationChecksPassAndKeepQuestionWithOptionsInOneBlock() throws IOException {
        UUID configId = UUID.randomUUID();
        MasterContentBatch batch = bilingualBatch("txn-bi-1r", configId, 16);
        PaperConfigMaster config = paperConfig(configId, 16, "BILINGUAL");
        PageCountMaster pcm = pageCount(16, "BILINGUAL", 4, 4);
        IdmlExportService service = serviceFor(batch, config, pcm);

        // Omitting rowFormat on bilingual papers defaults to ONE_ROW (stem + options combined in one cell per language).
        IdmlExportService.LayoutCheck check = service.checkLayout("txn-bi-1r", null, 12.0, null, null, 4);

        assertThat(check.contentPages()).isEqualTo(4);
        assertThat(check.pagesOver()).isZero();
        assertThat(check.overfullPages()).isEmpty();
        assertThat(check.validationChecks()).hasSize(7);
        assertThat(check.validationChecks()).allSatisfy(item -> assertThat(item.passed()).as(item.code()).isTrue());

        byte[] idml = service.export("txn-bi-1r", null, 12.0, null, null, 4, "tester");
        Map<String, String> xml = unzipText(idml);
        String stories = xml.entrySet().stream()
                .filter(e -> e.getKey().startsWith("Stories/Story_"))
                .map(Map.Entry::getValue)
                .reduce("", String::concat);
        assertThat(stories).contains("BodyRowCount=\"4\""); // 4 merged rows instead of 8 separate stem/options rows
        assertThat(stories).doesNotContain("BodyRowCount=\"8\"");
        assertThat(stories).doesNotContain("Name=\"0:4\"");
        assertThat(stories).contains("VerticalJustification=\"JustifyAlign\""); // shorter column balanced to identical height
        assertThat(stories).contains("LeftIndent=\"44\" FirstLineIndent=\"-20\"");
        assertThat(stories).contains("PointSize=\"15\"");
    }

    @Test
    void exportWithResolvedLayoutUsesUiSpacingAndHeightsWithoutMutatingSavedFormat() throws IOException {
        UUID configId = UUID.randomUUID();
        MasterContentBatch batch = monolingualBatch("txn-ui-sync", configId, 6);
        PaperConfigMaster config = paperConfig(configId, 6, "SINGLE");
        PageCountMaster pcm = pageCount(6, "SINGLE", 2, 6);
        IdmlExportService service = serviceFor(batch, config, pcm);

        var resolved = new com.qpaperqc.backend.web.dto.IdmlExportRequest.ResolvedLayout(
                List.of(6),
                List.of(3),
                List.of(true),
                List.of(
                        new com.qpaperqc.backend.web.dto.IdmlExportRequest.ResolvedQuestion("01", 4.5, 9.0, 2.25, 150.0, 180.0, null, null),
                        new com.qpaperqc.backend.web.dto.IdmlExportRequest.ResolvedQuestion("02", 4.5, 9.0, 2.25, 160.0, 180.0, null, null),
                        new com.qpaperqc.backend.web.dto.IdmlExportRequest.ResolvedQuestion("03", 4.5, 6.0, 2.25, 140.0, 175.0, null, null),
                        new com.qpaperqc.backend.web.dto.IdmlExportRequest.ResolvedQuestion("04", 4.5, 9.0, 2.25, 180.0, null, null, null),
                        new com.qpaperqc.backend.web.dto.IdmlExportRequest.ResolvedQuestion("05", 4.5, 9.0, 2.25, 180.0, null, null, null),
                        new com.qpaperqc.backend.web.dto.IdmlExportRequest.ResolvedQuestion("06", 4.5, 6.0, 2.25, 175.0, null, null, null)
                )
        );

        byte[] idml = service.export("txn-ui-sync", null, 12.0, "TWO_COLUMN", null, null, resolved, "tester");
        Map<String, String> xml = unzipText(idml);
        String stories = xml.entrySet().stream()
                .filter(e -> e.getKey().startsWith("Stories/Story_"))
                .map(Map.Entry::getValue)
                .reduce("", String::concat);
        assertThat(stories).contains("SpaceAfter=\"4.5\"");
        assertThat(stories).contains("SpaceAfter=\"2.25\"");
        assertThat(stories).contains("TextBottomInset=\"9\"");
        assertThat(stories).contains("MinimumHeight=\"180\"");
        assertThat(stories).contains("VerticalJustification=\"JustifyAlign\"");
        // Saved user format on batch remains null (untouched by UI auto-calibration)
        assertThat(batch.getIdmlSpaceAfterQuestion()).isNull();
        assertThat(batch.getIdmlSpaceAfterOptions()).isNull();
        assertThat(batch.getIdmlSpaceBetweenOptions()).isNull();
    }
}
