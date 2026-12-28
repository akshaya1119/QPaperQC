package com.qpaperqc.backend.application.idml;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.operator.Operator;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdfparser.PDFStreamParser;
import org.apache.pdfbox.pdfwriter.ContentStreamWriter;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Renders PDF cover pages to crisp PNG data URLs with text-showing operators stripped so all
 * original borders, boxes, grid cells, underlines, rules, watermarks, and logos stay pixel-exact
 * beneath editable text overlays.
 */
final class CoverPagePdfBackdropRenderer {

    private static final float RENDER_DPI = 125f;

    private static final Set<String> TEXT_SHOW_OPS = Set.of("Tj", "TJ", "'", "\"");

    private CoverPagePdfBackdropRenderer() {
    }

    /** Returns one PNG data URL per PDF page (or per split half when a page is a landscape 2-up spread). */
    static List<String> renderTextFreeBackdrops(byte[] pdfBytes) throws IOException {
        List<String> out = new ArrayList<>();
        try (PDDocument doc = Loader.loadPDF(pdfBytes)) {
            Set<Integer> visitedStreams = new HashSet<>();
            for (PDPage page : doc.getPages()) {
                stripTextFromPage(doc, page, visitedStreams);
            }
            PDFRenderer renderer = new PDFRenderer(doc);
            for (int p = 0; p < doc.getNumberOfPages(); p++) {
                PDPage page = doc.getPage(p);
                double w = (page.getCropBox() != null ? page.getCropBox() : page.getMediaBox()).getWidth();
                double h = (page.getCropBox() != null ? page.getCropBox() : page.getMediaBox()).getHeight();
                BufferedImage img = renderer.renderImageWithDPI(p, RENDER_DPI, ImageType.RGB);
                if (w > h * 1.25 && img.getWidth() >= 4) {
                    int mid = img.getWidth() / 2;
                    out.add(toPngDataUrl(img.getSubimage(0, 0, mid, img.getHeight())));
                    out.add(toPngDataUrl(img.getSubimage(mid, 0, img.getWidth() - mid, img.getHeight())));
                } else {
                    out.add(toPngDataUrl(img));
                }
            }
        }
        return out;
    }

    private static void stripTextFromPage(PDDocument doc, PDPage page, Set<Integer> visited) throws IOException {
        PDFStreamParser parser = new PDFStreamParser(page);
        List<Object> tokens = parser.parse();
        List<Object> filtered = dropTextShowingOps(tokens);
        PDStream newStream = new PDStream(doc);
        try (OutputStream os = newStream.createOutputStream(COSName.FLATE_DECODE)) {
            new ContentStreamWriter(os).writeTokens(filtered);
        }
        page.setContents(newStream);
        stripTextFromResources(page.getResources(), visited);
    }

    private static void stripTextFromResources(PDResources resources, Set<Integer> visited) throws IOException {
        if (resources == null) {
            return;
        }
        for (COSName name : resources.getXObjectNames()) {
            PDXObject xObj = resources.getXObject(name);
            if (xObj instanceof PDFormXObject form) {
                int id = System.identityHashCode(form.getCOSObject());
                if (!visited.add(id)) {
                    continue;
                }
                PDFStreamParser parser = new PDFStreamParser(form);
                List<Object> filtered = dropTextShowingOps(parser.parse());
                try (OutputStream os = form.getStream().createOutputStream(COSName.FLATE_DECODE)) {
                    new ContentStreamWriter(os).writeTokens(filtered);
                }
                stripTextFromResources(form.getResources(), visited);
            }
        }
    }

    /** Removes text-showing operators along with their immediately preceding operand tokens. */
    private static List<Object> dropTextShowingOps(List<Object> tokens) {
        List<Object> out = new ArrayList<>(tokens.size());
        List<Object> pendingOperands = new ArrayList<>();
        for (Object tok : tokens) {
            if (tok instanceof Operator op) {
                if (!TEXT_SHOW_OPS.contains(op.getName())) {
                    out.addAll(pendingOperands);
                    out.add(op);
                }
                pendingOperands.clear();
            } else {
                pendingOperands.add(tok);
            }
        }
        out.addAll(pendingOperands);
        return out;
    }

    private static String toPngDataUrl(BufferedImage img) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", baos);
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(baos.toByteArray());
    }
}
