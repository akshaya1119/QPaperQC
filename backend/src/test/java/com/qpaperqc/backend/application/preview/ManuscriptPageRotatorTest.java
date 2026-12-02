package com.qpaperqc.backend.application.preview;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ManuscriptPageRotatorTest {

    /** A portrait page (200 × 300 pt) with a black square in its top-left corner. */
    private static byte[] pdfWithMarkTopLeft(int rotateFlag, PDRectangle box) throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(box);
            page.setRotation(rotateFlag);
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.setNonStrokingColor(Color.BLACK);
                content.addRect(box.getLowerLeftX(), box.getUpperRightY() - 40, 40, 40);
                content.fill();
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    private record Rendered(int width, int height, String darkCorner) {
    }

    private static Rendered render(byte[] pdf) throws Exception {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getPage(0).getRotation()).isZero();
            BufferedImage image = new PDFRenderer(document).renderImage(0, 1f);
            int w = image.getWidth();
            int h = image.getHeight();
            String corner = null;
            if (dark(image, 5, 5)) corner = "top-left";
            if (dark(image, w - 6, 5)) corner = "top-right";
            if (dark(image, 5, h - 6)) corner = "bottom-left";
            if (dark(image, w - 6, h - 6)) corner = "bottom-right";
            return new Rendered(w, h, corner);
        }
    }

    private static boolean dark(BufferedImage image, int x, int y) {
        return (image.getRGB(x, y) & 0xFF) < 64;
    }

    private static final PDRectangle PORTRAIT = new PDRectangle(200, 300);

    @Test
    void clockwiseQuarterTurnsMoveTheTopLeftMarkAroundThePage() throws Exception {
        byte[] pdf = pdfWithMarkTopLeft(0, PORTRAIT);

        assertThat(render(ManuscriptPageRotator.rotatePdf(pdf, Map.of())))
                .isEqualTo(new Rendered(200, 300, "top-left"));
        assertThat(render(ManuscriptPageRotator.rotatePdf(pdf, Map.of(1, 90))))
                .isEqualTo(new Rendered(300, 200, "top-right"));
        assertThat(render(ManuscriptPageRotator.rotatePdf(pdf, Map.of(1, 180))))
                .isEqualTo(new Rendered(200, 300, "bottom-right"));
        assertThat(render(ManuscriptPageRotator.rotatePdf(pdf, Map.of(1, 270))))
                .isEqualTo(new Rendered(300, 200, "bottom-left"));
        assertThat(render(ManuscriptPageRotator.rotatePdf(pdf, Map.of(1, -90))))
                .isEqualTo(new Rendered(300, 200, "bottom-left"));
    }

    @Test
    void anExistingRotateFlagIsFoldedIntoTheContent() throws Exception {
        // Displayed turned 90° by the flag; turning a further 270° brings it back upright, flag cleared.
        byte[] pdf = pdfWithMarkTopLeft(90, PORTRAIT);

        assertThat(render(ManuscriptPageRotator.rotatePdf(pdf, Map.of())))
                .isEqualTo(new Rendered(300, 200, "top-right"));
        assertThat(render(ManuscriptPageRotator.rotatePdf(pdf, Map.of(1, 270))))
                .isEqualTo(new Rendered(200, 300, "top-left"));
    }

    @Test
    void aPageBoxNotStartingAtTheOriginIsHandled() throws Exception {
        byte[] pdf = pdfWithMarkTopLeft(0, new PDRectangle(50, 70, 200, 300));

        assertThat(render(ManuscriptPageRotator.rotatePdf(pdf, Map.of(1, 90))))
                .isEqualTo(new Rendered(300, 200, "top-right"));
    }

    @Test
    void anImageIsTurnedClockwise() throws Exception {
        BufferedImage image = new BufferedImage(20, 30, BufferedImage.TYPE_INT_RGB);
        for (int x = 0; x < 20; x++) for (int y = 0; y < 30; y++) image.setRGB(x, y, 0xFFFFFF);
        for (int x = 0; x < 5; x++) for (int y = 0; y < 5; y++) image.setRGB(x, y, 0x000000);
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(image, "png", png);

        BufferedImage turned = ImageIO.read(new ByteArrayInputStream(
                ManuscriptPageRotator.rotateImage(png.toByteArray(), 90)));

        assertThat(turned.getWidth()).isEqualTo(30);
        assertThat(turned.getHeight()).isEqualTo(20);
        assertThat(dark(turned, 28, 1)).isTrue();
        assertThat(dark(turned, 1, 1)).isFalse();
    }

    @Test
    void onlyQuarterTurnsAreAllowed() {
        assertThatThrownBy(() -> ManuscriptPageRotator.normalize(45)).isInstanceOf(IllegalArgumentException.class);
        assertThat(ManuscriptPageRotator.normalize(450)).isEqualTo(90);
        assertThat(ManuscriptPageRotator.normalize(-90)).isEqualTo(270);
    }
}
