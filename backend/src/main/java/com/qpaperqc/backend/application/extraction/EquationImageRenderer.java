package com.qpaperqc.backend.application.extraction;

import org.scilab.forge.jlatexmath.ParseException;
import org.scilab.forge.jlatexmath.TeXConstants;
import org.scilab.forge.jlatexmath.TeXFormula;
import org.scilab.forge.jlatexmath.TeXIcon;
import org.springframework.stereotype.Component;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.List;

/**
 * Renders a cell's mixed text+math content to a single PNG via JLaTeXMath (pure Java, in-process,
 * no system LaTeX install or network call) — excel-generator.md §3.3/§3.4.
 *
 * <p>Script support (§3.2 step 3) is deliberately ASCII-only: the spec's gate is "a script needs
 * a font registered for it, or the cell bails out to plain text" — we don't register any
 * additional non-Latin fonts (e.g. Devanagari), so any text segment outside ASCII correctly
 * bails out to the plain-text fallback per §3.2 step 5, rather than risking blank-box glyphs.
 * Pure-math cells (no surrounding non-ASCII prose) still render as images regardless of the
 * paper's language, since the gate only inspects the plain-text segments.
 */
@Component
public class EquationImageRenderer {

    // Rendered at 4x the intended on-screen size, then scaled back down in embedImage() —
    // rendering "at display size" (the old RENDER_POINT_SIZE=16 with no supersampling) gave
    // JLaTeXMath's rasterizer very few pixels per glyph to work with, so edges came out coarse/
    // jagged compared to KaTeX's live vector rendering on screen. Supersampling then downscaling
    // is the standard fix for a raster renderer that has to compete with a vector one.
    public static final int SUPERSAMPLE_FACTOR = 4;
    private static final int RENDER_POINT_SIZE = 16 * SUPERSAMPLE_FACTOR;
    private static final int IMAGE_PADDING_PX = 4 * SUPERSAMPLE_FACTOR;

    public boolean isScriptSupported(List<LatexSegment> segments) {
        for (LatexSegment segment : segments) {
            if (segment.isMath()) {
                continue;
            }
            for (int i = 0; i < segment.text().length(); i++) {
                if (segment.text().charAt(i) > 127) {
                    return false;
                }
            }
        }
        return true;
    }

    public int surroundingTextLength(List<LatexSegment> segments) {
        int total = 0;
        for (LatexSegment segment : segments) {
            if (!segment.isMath()) {
                total += segment.text().trim().length();
            }
        }
        return total;
    }

    /** Builds one combined LaTeX expression for the whole cell — §3.3. */
    public String combinedLatex(List<LatexSegment> segments) {
        StringBuilder result = new StringBuilder();
        for (LatexSegment segment : segments) {
            if (segment.isMath()) {
                result.append(' ').append(segment.text()).append(' ');
            } else if (!segment.text().isBlank()) {
                result.append("\\text{").append(escapeForTextMode(segment.text())).append('}');
            }
        }
        return result.toString().trim();
    }

    private String escapeForTextMode(String text) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\textbackslash{}");
                case '~' -> sb.append("\\textasciitilde{}");
                case '^' -> sb.append("\\textasciicircum{}");
                case '&', '%', '$', '#', '_', '{', '}' -> sb.append('\\').append(c);
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    /** Renders LaTeX to a white-background PNG image. Throws {@link InvalidLatexException} on malformed input. */
    public BufferedImage renderPng(String latex) {
        try {
            TeXFormula formula = new TeXFormula(latex);
            TeXIcon icon = formula.createTeXIcon(TeXConstants.STYLE_DISPLAY, RENDER_POINT_SIZE);
            icon.setInsets(new Insets(IMAGE_PADDING_PX, IMAGE_PADDING_PX, IMAGE_PADDING_PX, IMAGE_PADDING_PX));

            BufferedImage image = new BufferedImage(
                    Math.max(1, icon.getIconWidth()), Math.max(1, icon.getIconHeight()), BufferedImage.TYPE_INT_RGB);
            Graphics2D g2 = image.createGraphics();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(Color.WHITE);
            g2.fillRect(0, 0, image.getWidth(), image.getHeight());
            icon.paintIcon(null, g2, 0, 0);
            g2.dispose();
            return image;
        } catch (ParseException e) {
            throw new InvalidLatexException("Could not parse LaTeX: " + latex, e);
        }
    }
}
