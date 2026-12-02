package com.qpaperqc.backend.application.idml;

import com.qpaperqc.backend.application.extraction.LatexSegment;
import com.qpaperqc.backend.application.extraction.LatexSegmentParser;
import com.qpaperqc.backend.application.extraction.SimpleMathText;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Question text as InDesign character runs, with superscripts and subscripts set the way InDesign
 * itself sets them: an ordinary character in a range with {@code Position="Superscript"} /
 * {@code "Subscript"}. That works in every font — the ready-made characters (₂ ³ …) exist in few
 * fonts (Adobe Devanagari, the template's, has no subscript digits, so "O₂" lost its 2).
 *
 * <p>Both ways extraction records them are handled: those characters in plain text ("O₂", "side³"),
 * and simple math ({@code $x^2$}, {@code $H_2O$}) via {@link SimpleMathText}, as the Excel export
 * does. Math that needs real 2D layout (a sum, an integral…) has no text form; its LaTeX is written
 * without the {@code $} delimiters, as the Excel export's last fallback does.
 */
final class IdmlRichText {

    enum Position { NORMAL, SUPERSCRIPT, SUBSCRIPT }

    /** A run of text in one position; {@code text == null} is a line break. */
    record Piece(String text, Position position) {
        static Piece lineBreak() {
            return new Piece(null, Position.NORMAL);
        }

        boolean isBreak() {
            return text == null;
        }
    }

    private static final Map<Character, Character> SUPERSCRIPTS = Map.ofEntries(
            Map.entry('⁰', '0'), Map.entry('¹', '1'), Map.entry('²', '2'), Map.entry('³', '3'),
            Map.entry('⁴', '4'), Map.entry('⁵', '5'), Map.entry('⁶', '6'), Map.entry('⁷', '7'),
            Map.entry('⁸', '8'), Map.entry('⁹', '9'), Map.entry('⁺', '+'), Map.entry('⁻', '-'),
            Map.entry('⁼', '='), Map.entry('⁽', '('), Map.entry('⁾', ')'), Map.entry('ⁿ', 'n'),
            Map.entry('ⁱ', 'i'));

    private static final Map<Character, Character> SUBSCRIPTS = Map.ofEntries(
            Map.entry('₀', '0'), Map.entry('₁', '1'), Map.entry('₂', '2'), Map.entry('₃', '3'),
            Map.entry('₄', '4'), Map.entry('₅', '5'), Map.entry('₆', '6'), Map.entry('₇', '7'),
            Map.entry('₈', '8'), Map.entry('₉', '9'), Map.entry('₊', '+'), Map.entry('₋', '-'),
            Map.entry('₌', '='), Map.entry('₍', '('), Map.entry('₎', ')'), Map.entry('ₐ', 'a'),
            Map.entry('ₑ', 'e'), Map.entry('ₒ', 'o'), Map.entry('ₓ', 'x'));

    private IdmlRichText() {
    }

    /** {@code text} as runs; consecutive runs in the same position are merged. */
    static List<Piece> pieces(String text) {
        List<Piece> pieces = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return pieces;
        }
        for (LatexSegment segment : LatexSegmentParser.parse(text)) {
            if (!segment.isMath()) {
                addSplittingScriptCharacters(pieces, segment.text(), Position.NORMAL);
                continue;
            }
            Optional<List<SimpleMathText.Run>> runs = SimpleMathText.tryConvert(segment.text());
            if (runs.isEmpty()) {
                addSplittingScriptCharacters(pieces, segment.text(), Position.NORMAL);
                continue;
            }
            for (SimpleMathText.Run run : runs.get()) {
                addSplittingScriptCharacters(pieces, run.text(), switch (run.scriptType()) {
                    case SUPERSCRIPT -> Position.SUPERSCRIPT;
                    case SUBSCRIPT -> Position.SUBSCRIPT;
                    case NORMAL -> Position.NORMAL;
                });
            }
        }
        return pieces;
    }

    /** A superscript/subscript character becomes its ordinary character in that position (already
     * raised text stays as it is — "²" inside a superscript is just "2" there). */
    private static void addSplittingScriptCharacters(List<Piece> pieces, String text, Position position) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (SUPERSCRIPTS.containsKey(c)) {
                add(pieces, String.valueOf(SUPERSCRIPTS.get(c)), position == Position.NORMAL ? Position.SUPERSCRIPT : position);
            } else if (SUBSCRIPTS.containsKey(c)) {
                add(pieces, String.valueOf(SUBSCRIPTS.get(c)), position == Position.NORMAL ? Position.SUBSCRIPT : position);
            } else {
                add(pieces, String.valueOf(c), position);
            }
        }
    }

    private static void add(List<Piece> pieces, String text, Position position) {
        if (!pieces.isEmpty()) {
            Piece last = pieces.get(pieces.size() - 1);
            if (!last.isBreak() && last.position() == position) {
                pieces.set(pieces.size() - 1, new Piece(last.text() + text, position));
                return;
            }
        }
        pieces.add(new Piece(text, position));
    }

    /** Appends {@code more} to {@code pieces}, merging across the seam. */
    static void append(List<Piece> pieces, List<Piece> more) {
        for (Piece piece : more) {
            if (piece.isBreak()) {
                pieces.add(piece);
            } else {
                add(pieces, piece.text(), piece.position());
            }
        }
    }

    /**
     * The pieces as {@code <CharacterStyleRange>} elements — one per run of the same position — each
     * carrying {@code attributes} (e.g. {@code PointSize="12"}) plus its Position.
     */
    static String render(List<Piece> pieces, String attributes, String indent) {
        return render(pieces, attributes, "", indent);
    }

    /** Same, with {@code properties} (e.g. a {@code <Leading>} element) written inside every range. */
    static String render(List<Piece> pieces, String attributes, String properties, String indent) {
        StringBuilder out = new StringBuilder();
        Position open = null;
        for (Piece piece : pieces) {
            Position position = piece.position(); // a line break is always NORMAL — never raised or lowered
            if (open != position) {
                if (open != null) {
                    out.append(indent).append("</CharacterStyleRange>\n");
                }
                out.append(indent).append("<CharacterStyleRange AppliedCharacterStyle=\"CharacterStyle/$ID/[No character style]\"")
                        .append(attributes)
                        .append(switch (position) {
                            case SUPERSCRIPT -> " Position=\"Superscript\"";
                            case SUBSCRIPT -> " Position=\"Subscript\"";
                            case NORMAL -> "";
                        })
                        .append(">\n");
                if (!properties.isEmpty()) {
                    out.append(indent).append("\t<Properties>").append(properties).append("</Properties>\n");
                }
                open = position;
            }
            out.append(indent).append('\t')
                    .append(piece.isBreak() ? "<Br />" : "<Content>" + IdmlTemplateGenerator.escape(piece.text()) + "</Content>")
                    .append('\n');
        }
        if (open != null) {
            out.append(indent).append("</CharacterStyleRange>\n");
        }
        return out.toString();
    }
}
