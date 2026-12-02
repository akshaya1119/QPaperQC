package com.qpaperqc.backend.application.extraction;

import com.qpaperqc.backend.infrastructure.config.GeminiProperties;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Automatic re-run for missing questions, driven by a stand-in for Gemini. A paper of two batches:
 * batch 1 (pages 1–2) holds a Hindi section Q31–40 (page 1) and its English alternative Q31–40
 * (page 2); batch 2 (pages 3–4) holds a third alternative, an Urdu section Q31–40.
 */
class MissingQuestionRerunTest {

    private static final GeminiProperties PROPS = new GeminiProperties("", "", "", 1, 480, 0, 65536, 2, 2);

    private static QuestionRow q(int n, String language, String text, int page) {
        return new QuestionRow(String.valueOf(n), language, text, List.of("a", "b"), List.of(), null, page, null, null,
                null, "SINGLE", n % 2 == 0 ? "RIGHT" : "LEFT");
    }

    /** Batch 1 as read: page-relative pages 1–2. {@code skipEnglishFrom31To34} reproduces the real skip. */
    private static List<QuestionRow> batch1(boolean skipEnglishFrom31To34, boolean translateOne) {
        List<QuestionRow> rows = new ArrayList<>();
        for (int n = 31; n <= 40; n++) rows.add(q(n, "HINDI", "हिंदी प्रश्न संख्या " + n, 1));
        for (int n = 31; n <= 40; n++) {
            if (skipEnglishFrom31To34 && n <= 34) continue;
            rows.add(q(n, "ENGLISH", "English question number " + n, 2));
        }
        if (translateOne) {
            // the Hindi section's Q31 came back translated into English — must never be accepted
            rows.set(0, q(31, "HINDI", "Translated Hindi question 31", 1));
        }
        return rows;
    }

    private static List<QuestionRow> batch2() {
        List<QuestionRow> rows = new ArrayList<>();
        for (int n = 31; n <= 40; n++) rows.add(q(n, "URDU", "اردو سوال نمبر " + n, 1));
        return rows;
    }

    /** Stand-in for Gemini: batch 1 answers come from {@code firstBatchAnswers} in call order. */
    private static GeminiExtractionClient stub(AtomicInteger batch1Calls, IntFunction<List<QuestionRow>> firstBatchAnswers) {
        return new GeminiExtractionClient(PROPS, new ObjectMapper()) {
            @Override
            public GeminiChunkResult extractChunk(byte[] pdfBytes, PaperLanguage language, ExtractionOptions options,
                                                  StreamProgressListener listener) {
                boolean isBatch1 = pdfBytes[0] == 1;
                List<QuestionRow> rows = isBatch1 ? firstBatchAnswers.apply(batch1Calls.getAndIncrement()) : batch2();
                return new GeminiChunkResult(rows, List.of(), false);
            }
        };
    }

    @SuppressWarnings("unchecked")
    private static QuestionGroupStitcher.Part run(GeminiExtractionClient client) throws Exception {
        QuestionExtractionService service = new QuestionExtractionService(new PdfSplitterService(), client, PROPS, null, null, null);
        List<PdfSplitterService.PdfChunk> chunks = List.of(
                new PdfSplitterService.PdfChunk(new byte[] {1}, 1, 2),
                new PdfSplitterService.PdfChunk(new byte[] {2}, 3, 2));

        Method extract = QuestionExtractionService.class.getDeclaredMethod("extractChunkResplitting", byte[].class,
                PaperLanguage.class, int.class, int.class, ExtractionOptions.class,
                Class.forName(QuestionExtractionService.class.getName() + "$AbsolutePageProgress"));
        extract.setAccessible(true);
        Object noProgress = java.lang.reflect.Proxy.newProxyInstance(QuestionExtractionService.class.getClassLoader(),
                new Class<?>[] {Class.forName(QuestionExtractionService.class.getName() + "$AbsolutePageProgress")},
                (proxy, m, args) -> null);
        List<QuestionGroupStitcher.Part> parts = new ArrayList<>();
        for (PdfSplitterService.PdfChunk chunk : chunks) {
            parts.add((QuestionGroupStitcher.Part) extract.invoke(service, chunk.bytes(), PaperLanguage.BILINGUAL, 0,
                    chunk.startPage(), new ExtractionOptions(false, false), noProgress));
        }

        Method rerun = QuestionExtractionService.class.getDeclaredMethod("rerunBatchesWithMissingQuestions", String.class,
                List.class, List.class, PaperLanguage.class, ExtractionOptions.class, ExecutorService.class, List.class);
        rerun.setAccessible(true);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            return (QuestionGroupStitcher.Part) rerun.invoke(service, "PM-TEST", chunks, parts, PaperLanguage.BILINGUAL, new ExtractionOptions(false, false), executor, new ArrayList<String>());
        } finally {
            executor.shutdown();
        }
    }

    private static long englishCount(QuestionGroupStitcher.Part result) {
        return result.rows().stream().filter(r -> "ENGLISH".equals(r.language())).count();
    }

    @Test
    void rerunThatFindsTheMissingQuestionsIsKept() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        // first read skips English Q31–34; the re-run returns the complete batch
        QuestionGroupStitcher.Part result = run(stub(calls, call -> batch1(call == 0, false)));

        assertEquals(10, englishCount(result));
        assertEquals(2, calls.get(), "batch 1 read once, then re-run once");
        assertTrue(ExtractionConsistencyCheck.findMissing(result.rows(), true).isEmpty());
    }

    @Test
    void rerunThatTranslatesIsRejectedEvenIfComplete() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        // first read skips Q31–34; every later read is complete but translates one Hindi question
        QuestionGroupStitcher.Part result = run(stub(calls, call -> call == 0 ? batch1(true, false) : batch1(false, true)));

        assertEquals(6, englishCount(result), "the translated re-run must not replace the clean first read");
        assertTrue(result.rows().stream().noneMatch(r -> r.question().startsWith("Translated")));
    }

    @Test
    void nothingMissingMeansNoRerun() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        QuestionGroupStitcher.Part result = run(stub(calls, call -> batch1(false, false)));

        assertEquals(10, englishCount(result));
        assertEquals(1, calls.get());
    }
}
