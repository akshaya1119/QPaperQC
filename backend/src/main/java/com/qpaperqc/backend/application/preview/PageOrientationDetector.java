package com.qpaperqc.backend.application.preview;

import com.qpaperqc.backend.application.ai.AiUsageContext;
import com.qpaperqc.backend.application.qc.GeminiQcClient;
import com.qpaperqc.backend.application.qc.GeminiQcClient.CaptionedImage;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Suggests which manuscript pages are turned the wrong way, for Preview Manuscript. Each page is
 * rendered small (enough to see which way the text runs, not to read it) and sent to the AI in
 * batches; it answers with the clockwise turn that would make each page upright, or "unsure" for a
 * page without readable text. Only a suggestion — the user decides on the Preview screen.
 */
@Component
public class PageOrientationDetector {

    private static final Logger log = LoggerFactory.getLogger(PageOrientationDetector.class);

    static final int PAGES_PER_CALL = 10;
    private static final int CONCURRENT_CALLS = 4;
    /** Longest side of the rendered page, in pixels. */
    private static final int RENDER_LONG_SIDE = 800;

    private static final String SYSTEM_PROMPT = """
            You check the orientation of scanned exam-paper pages. Each image is one page, preceded by its
            page label. For every page, decide how many degrees the page must be turned CLOCKWISE so that its
            printed or handwritten text reads normally (upright, left to right / top to bottom):
            "0" if it is already upright, "90", "180" or "270" otherwise.
            The text may be English, Hindi (Devanagari) or another Indian script. Judge by the lines of text,
            not by diagrams or tables. Answer "UNSURE" for a blank page, a page with no readable text, or when
            you cannot tell — never guess.
            """;

    private static final Map<String, Object> RESPONSE_SCHEMA = Map.of(
            "type", "OBJECT",
            "properties", Map.of(
                    "pages", Map.of(
                            "type", "ARRAY",
                            "items", Map.of(
                                    "type", "OBJECT",
                                    "properties", Map.of(
                                            "page", Map.of("type", "INTEGER"),
                                            "turn", Map.of("type", "STRING",
                                                    "enum", List.of("0", "90", "180", "270", "UNSURE"))),
                                    "required", List.of("page", "turn")))),
            "required", List.of("pages"));

    private final GeminiQcClient client;

    public PageOrientationDetector(GeminiQcClient client) {
        this.client = client;
    }

    /**
     * @return one entry per page (in page order): the suggested clockwise turn, or null where the AI
     * could not tell. Pages are judged as they are displayed now (any /Rotate flag applied).
     */
    public List<Integer> detect(byte[] file, String contentType) {
        List<byte[]> pages = "application/pdf".equals(contentType) ? renderPdfPages(file) : List.of(renderImage(file));

        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_CALLS);
        try {
            List<CompletableFuture<Integer[]>> futures = new ArrayList<>();
            for (int start = 0; start < pages.size(); start += PAGES_PER_CALL) {
                int from = start;
                int to = Math.min(start + PAGES_PER_CALL, pages.size());
                futures.add(CompletableFuture.supplyAsync(() -> detectBatch(pages, from, to), AiUsageContext.propagating(executor)));
            }
            Integer[] all = new Integer[pages.size()];
            int start = 0;
            for (CompletableFuture<Integer[]> future : futures) {
                Integer[] part = future.join();
                System.arraycopy(part, 0, all, start, part.length);
                start += part.length;
            }
            return Arrays.asList(all);
        } finally {
            executor.shutdownNow();
        }
    }

    private Integer[] detectBatch(List<byte[]> pages, int from, int to) {
        List<CaptionedImage> images = new ArrayList<>();
        for (int i = from; i < to; i++) {
            images.add(new CaptionedImage("Page " + (i + 1) + ":", pages.get(i), "image/jpeg"));
        }
        MDC.put(GeminiQcClient.MDC_RULE, "Page orientation");
        try {
            JsonNode response = client.callWithImages(SYSTEM_PROMPT,
                    "Pages " + (from + 1) + " to " + to + " of the manuscript follow. Report every page.",
                    images, RESPONSE_SCHEMA);
            return parse(response, from, to);
        } finally {
            MDC.remove(GeminiQcClient.MDC_RULE);
        }
    }

    /** Pages the response leaves out, or answers outside the batch, stay null (= unsure). */
    static Integer[] parse(JsonNode response, int from, int to) {
        Integer[] turns = new Integer[to - from];
        for (JsonNode entry : response.path("pages")) {
            int page = entry.path("page").asInt(-1);
            String turn = entry.path("turn").asString("");
            if (page < from + 1 || page > to) {
                continue;
            }
            turns[page - from - 1] = switch (turn) {
                case "0" -> 0;
                case "90" -> 90;
                case "180" -> 180;
                case "270" -> 270;
                default -> null;
            };
        }
        return turns;
    }

    private static List<byte[]> renderPdfPages(byte[] pdf) {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFRenderer renderer = new PDFRenderer(document);
            List<byte[]> pages = new ArrayList<>(document.getNumberOfPages());
            for (int i = 0; i < document.getNumberOfPages(); i++) {
                PDRectangle box = document.getPage(i).getCropBox();
                float scale = RENDER_LONG_SIDE / Math.max(box.getWidth(), box.getHeight());
                pages.add(toJpeg(renderer.renderImage(i, scale, ImageType.GRAY)));
            }
            return pages;
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the manuscript's pages", e);
        }
    }

    private static byte[] renderImage(byte[] image) {
        try {
            BufferedImage source = ImageIO.read(new ByteArrayInputStream(image));
            if (source == null) {
                throw new IllegalArgumentException("This image type can't be checked — please upload it as a PDF");
            }
            double scale = Math.min(1.0, (double) RENDER_LONG_SIDE / Math.max(source.getWidth(), source.getHeight()));
            int w = Math.max(1, (int) Math.round(source.getWidth() * scale));
            int h = Math.max(1, (int) Math.round(source.getHeight() * scale));
            BufferedImage small = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_GRAY);
            Graphics2D g = small.createGraphics();
            try {
                g.drawImage(source, 0, 0, w, h, null);
            } finally {
                g.dispose();
            }
            return toJpeg(small);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read the manuscript image", e);
        }
    }

    private static byte[] toJpeg(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "jpg", out)) {
            throw new IOException("No JPEG writer available");
        }
        log.debug("Rendered orientation page {}x{} ({} bytes)", image.getWidth(), image.getHeight(), out.size());
        return out.toByteArray();
    }
}
