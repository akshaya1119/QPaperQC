package com.qpaperqc.backend.application.preview;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.util.Matrix;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;

/**
 * Turns manuscript pages by quarter turns for Preview Manuscript.
 *
 * <p>A PDF page is turned by rewriting its content into the turned position (a transform around the
 * existing content, with the page box swapped) rather than only setting the page's /Rotate flag:
 * every reader honours the drawn content, while the flag is easy for a reader to ignore — the
 * extraction pipeline sends PDF pages to the AI and crops diagrams from rendered pages, and both
 * must see the page upright. Images inside the page are left untouched, so nothing is lost. A page
 * that already carried a /Rotate flag is folded in the same way, so the saved file has none.
 *
 * <p>A single-image manuscript is redrawn turned and saved as PNG (lossless).
 */
public final class ManuscriptPageRotator {

    private ManuscriptPageRotator() {
    }

    /**
     * @param turns 1-indexed page → clockwise turn in degrees (any multiple of 90); pages not listed
     *              stay as they are displayed now
     */
    public static byte[] rotatePdf(byte[] pdf, Map<Integer, Integer> turns) {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            int pageNumber = 0;
            for (PDPage page : document.getPages()) {
                pageNumber++;
                int total = normalize(page.getRotation() + turns.getOrDefault(pageNumber, 0));
                bake(document, page, total);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not turn the manuscript's pages", e);
        }
    }

    /** Draws the page's content turned {@code clockwise} degrees on a page box sized to match, and clears /Rotate. */
    private static void bake(PDDocument document, PDPage page, int clockwise) throws IOException {
        page.setRotation(0);
        if (clockwise == 0) {
            return;
        }
        PDRectangle box = page.getCropBox();
        float x0 = box.getLowerLeftX();
        float y0 = box.getLowerLeftY();
        float w = box.getWidth();
        float h = box.getHeight();

        // Maps the box's content (after moving its corner to the origin) to the turned page —
        // e.g. for 90° the top-left corner (0, h) lands at the new top-left (0, w)… see the test.
        Matrix turn = switch (clockwise) {
            case 90 -> new Matrix(0, -1, 1, 0, 0, w);
            case 180 -> new Matrix(-1, 0, 0, -1, w, h);
            case 270 -> new Matrix(0, 1, -1, 0, h, 0);
            default -> throw new IllegalArgumentException("Not a quarter turn: " + clockwise);
        };

        try (PDPageContentStream before = new PDPageContentStream(document, page,
                PDPageContentStream.AppendMode.PREPEND, true)) {
            before.saveGraphicsState();
            before.transform(turn);
            before.transform(Matrix.getTranslateInstance(-x0, -y0));
        }
        try (PDPageContentStream after = new PDPageContentStream(document, page,
                PDPageContentStream.AppendMode.APPEND, true)) {
            after.restoreGraphicsState();
        }

        PDRectangle turned = clockwise == 180 ? new PDRectangle(w, h) : new PDRectangle(h, w);
        page.setMediaBox(turned);
        page.setCropBox(turned);
        // The other page boxes and any links / form fields would sit in the old position; manuscripts
        // are scans, so drop them.
        for (COSName key : new COSName[] {COSName.TRIM_BOX, COSName.BLEED_BOX, COSName.ART_BOX, COSName.ANNOTS}) {
            page.getCOSObject().removeItem(key);
        }
    }

    /** Draws a single image turned {@code clockwise} degrees; returns PNG bytes. */
    public static byte[] rotateImage(byte[] image, int clockwise) {
        try {
            BufferedImage source = ImageIO.read(new ByteArrayInputStream(image));
            if (source == null) {
                throw new IllegalArgumentException("This image type can't be turned — please upload it as a PDF");
            }
            int turn = normalize(clockwise);
            int w = source.getWidth();
            int h = source.getHeight();
            boolean swap = turn == 90 || turn == 270;
            BufferedImage target = new BufferedImage(swap ? h : w, swap ? w : h,
                    source.getColorModel().hasAlpha() ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
            Graphics2D g = target.createGraphics();
            try {
                switch (turn) {
                    case 90 -> {
                        g.translate(h, 0);
                        g.rotate(Math.PI / 2);
                    }
                    case 180 -> {
                        g.translate(w, h);
                        g.rotate(Math.PI);
                    }
                    case 270 -> {
                        g.translate(0, w);
                        g.rotate(-Math.PI / 2);
                    }
                    default -> {
                    }
                }
                g.drawImage(source, 0, 0, null);
            } finally {
                g.dispose();
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            ImageIO.write(target, "png", out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException("Could not turn the manuscript image", e);
        }
    }

    static int normalize(int degrees) {
        int d = ((degrees % 360) + 360) % 360;
        if (d % 90 != 0) {
            throw new IllegalArgumentException("Pages can only be turned in steps of 90°");
        }
        return d;
    }
}
