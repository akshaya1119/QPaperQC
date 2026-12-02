package com.qpaperqc.backend.application.utility;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.io.IOUtils;
import org.apache.pdfbox.pdfwriter.compress.CompressParameters;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;

/**
 * Utility → Compress PDF: shrinks a scanned manuscript so it fits the 40 MB upload limit. Scanned
 * papers are large because each page is a high-resolution image; this re-encodes those page images
 * at a resolution still comfortable for reading and AI extraction (~200 DPI, JPEG) and leaves typed
 * text, vector drawings, transparent images and 1-bit (black-and-white) scans untouched. An image is
 * only replaced when the new encoding is actually smaller.
 *
 * <p>Built on PDFBox (already a dependency) rather than an external tool, by the user's choice — so
 * nothing extra is installed on the shared production server. The file is worked on from a temp
 * file with a temp-file stream cache, so a 100 MB PDF isn't held in memory whole; only one
 * compression runs at a time, to keep the shared server responsive.
 */
@Service
public class PdfCompressionService {

    private static final Logger log = LoggerFactory.getLogger(PdfCompressionService.class);

    /** 200 rather than 150: at 150 DPI the AI misread fine marks (bars over repeating decimals) far more
     * often; 200 keeps them while still bringing a typical 100 MB scan well under the 40 MB limit. */
    private static final float TARGET_DPI = 200f;
    private static final float JPEG_QUALITY = 0.7f;
    /** Images smaller than this (in pixels) are logos/icons — not worth touching. */
    private static final long MIN_PIXELS = 300L * 300L;

    private final Semaphore oneAtATime = new Semaphore(1);

    public record Result(File file, long originalBytes, long compressedBytes, int imagesRecompressed) {

        public boolean reduced() {
            return compressedBytes < originalBytes;
        }
    }

    /**
     * Compresses {@code input} into a new temp file (the caller deletes it). If nothing could be
     * made smaller, the result is a copy of the original, so the user never gets a bigger file.
     */
    public Result compress(File input) throws IOException {
        try {
            if (!oneAtATime.tryAcquire(5, TimeUnit.MINUTES)) {
                throw new IllegalStateException("Another PDF is being compressed — please try again in a minute.");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Compression was interrupted.");
        }
        long started = System.nanoTime();
        try {
            File output = Files.createTempFile("qpaperqc-compressed-", ".pdf").toFile();
            int recompressed;
            try (PDDocument document = Loader.loadPDF(input, "", null, null, IOUtils.createTempFileOnlyStreamCache())) {
                Map<COSStream, PDImageXObject> done = new IdentityHashMap<>();
                int[] count = {0};
                for (PDPage page : document.getPages()) {
                    compressResources(document, page.getResources(), page.getMediaBox(), done, count, 0);
                }
                recompressed = count[0];
                // Classic cross-reference table, not compressed object streams: PDFBox 3.0.3 wrote an
                // invalid xref entry with object-stream compression on a real 48-page scan (viewers
                // silently repaired it, stricter tools rejected it). The size cost is negligible —
                // the images are what make these files large.
                document.save(output, CompressParameters.NO_COMPRESSION);
            }

            long originalBytes = input.length();
            if (output.length() >= originalBytes) {
                Files.copy(input.toPath(), output.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            Result result = new Result(output, originalBytes, output.length(), recompressed);
            log.info("PDF compression: {} -> {} bytes, {} image(s) recompressed, {} ms",
                    originalBytes, result.compressedBytes(), recompressed, (System.nanoTime() - started) / 1_000_000);
            return result;
        } finally {
            oneAtATime.release();
        }
    }

    /** Walks a page's (or form's) images; form XObjects can nest images of their own. */
    private void compressResources(PDDocument document, PDResources resources, PDRectangle pageBox,
                                   Map<COSStream, PDImageXObject> done, int[] count, int depth) throws IOException {
        if (resources == null || depth > 10) {
            return;
        }
        for (COSName name : resources.getXObjectNames()) {
            PDXObject xObject;
            try {
                xObject = resources.getXObject(name);
            } catch (IOException e) {
                continue;
            }
            if (xObject instanceof PDImageXObject image) {
                COSStream original = image.getCOSObject();
                PDImageXObject replacement = done.containsKey(original)
                        ? done.get(original)
                        : recompress(document, image, pageBox);
                done.put(original, replacement);
                if (replacement != null) {
                    resources.put(name, replacement);
                    count[0]++;
                }
            } else if (xObject instanceof PDFormXObject form) {
                compressResources(document, form.getResources(), pageBox, done, count, depth + 1);
            }
        }
    }

    /** Null = leave this image as it is. */
    private PDImageXObject recompress(PDDocument document, PDImageXObject image, PDRectangle pageBox) {
        try {
            if (image.isStencil() || image.getSoftMask() != null || image.getBitsPerComponent() == 1
                    || (long) image.getWidth() * image.getHeight() < MIN_PIXELS) {
                return null;
            }

            // An image filling the page at TARGET_DPI is at most this many pixels across/down;
            // a smaller placement only ever needs fewer, so this never under-samples.
            double maxWidth = pageBox.getWidth() / 72.0 * TARGET_DPI;
            double maxHeight = pageBox.getHeight() / 72.0 * TARGET_DPI;
            double scale = Math.min(1.0, Math.max(maxWidth / image.getWidth(), maxHeight / image.getHeight()));
            boolean alreadyJpeg = "jpg".equals(image.getSuffix());
            if (scale >= 1.0 && alreadyJpeg) {
                return null; // re-encoding a right-sized JPEG rarely helps and only loses quality
            }

            BufferedImage source = image.getImage();
            boolean gray = image.getColorSpace() != null && image.getColorSpace().getNumberOfComponents() == 1;
            int width = Math.max(1, (int) Math.round(image.getWidth() * scale));
            int height = Math.max(1, (int) Math.round(image.getHeight() * scale));
            BufferedImage target = new BufferedImage(width, height,
                    gray ? BufferedImage.TYPE_BYTE_GRAY : BufferedImage.TYPE_INT_RGB);
            Graphics2D g = target.createGraphics();
            try {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g.drawImage(source, 0, 0, width, height, null);
            } finally {
                g.dispose();
            }

            PDImageXObject jpeg = JPEGFactory.createFromImage(document, target, JPEG_QUALITY);
            return jpeg.getCOSObject().getLength() < image.getCOSObject().getLength() ? jpeg : null;
        } catch (Exception | OutOfMemoryError e) {
            // An unusual colour space or a corrupt image — keep the original rather than fail the file.
            log.debug("Skipping an image during PDF compression: {}", e.toString());
            return null;
        }
    }
}
