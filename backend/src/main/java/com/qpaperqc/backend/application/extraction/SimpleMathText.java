package com.qpaperqc.backend.application.extraction;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Converts a math segment's LaTeX into plain-text runs with superscript/subscript flags, for the
 * (common) case where it doesn't need real 2D layout — a base plus simple exponents/subscripts,
 * a handful of symbol macros ({@code \times}, {@code \leq}, ...), and square/cube/4th roots.
 * Excel has no equation layout engine, but it does support real superscript/subscript text
 * formatting, so these don't need to be rendered as images at all: real text is searchable,
 * copyable, and always crisp.
 *
 * <p>{@code \sqrt{X}} becomes the radical Unicode character (√/∛/∜, per the root index) followed
 * by {@code X}'s own converted text — wrapped in plain parentheses whenever {@code X} has more
 * than one top-level term (e.g. {@code \sqrt{a+b}} → "√(a+b)"), since ordinary parentheses are
 * standard, unambiguous grouping notation in plain text — no drawn radical bar is needed to make
 * it readable, only something to mark where the radicand starts and ends. A single-term radicand
 * ({@code \sqrt{81^5}} → "√81⁵") needs no parens at all, same as it wouldn't in handwriting.
 *
 * <p>{@code \frac{A}{B}} gets the same treatment as plain slash notation, {@code A/B} — again
 * parenthesizing either side only if it has more than one top-level term (e.g.
 * {@code \frac{a+b}{c+d}} → "(a+b)/(c+d)"), never a stacked fraction bar (Excel cell text can't
 * draw one). {@code \frac{1}{\sqrt{81^4}}} → "1/√81⁴" needs no parens on either side, since a
 * bare number and an already-self-contained root are both single terms.
 *
 * <p>Anything still requiring actual geometry — roots with index ≥5 (no single Unicode character
 * exists for those), {@code \sum}, {@code \int}, {@code \lim}, unrecognized commands — returns
 * empty, and the caller falls back to the existing image-rendering path (excel-generator.md §3)
 * unchanged.
 */
public final class SimpleMathText {

    private static final Map<String, String> SYMBOL_MACROS = Map.ofEntries(
            Map.entry("\\times", "×"),
            Map.entry("\\div", "÷"),
            Map.entry("\\pm", "±"),
            Map.entry("\\mp", "∓"),
            Map.entry("\\cdot", "·"),
            Map.entry("\\leq", "≤"),
            Map.entry("\\geq", "≥"),
            Map.entry("\\neq", "≠"),
            Map.entry("\\approx", "≈"),
            Map.entry("\\rightarrow", "→"),
            Map.entry("\\leftarrow", "←"),
            Map.entry("\\infty", "∞"),
            // Greek letters and the science symbols question papers use (hapticity η, ΔH, 25°C, ⇌…).
            Map.entry("\\alpha", "α"),
            Map.entry("\\beta", "β"),
            Map.entry("\\gamma", "γ"),
            Map.entry("\\delta", "δ"),
            Map.entry("\\epsilon", "ε"),
            Map.entry("\\zeta", "ζ"),
            Map.entry("\\eta", "η"),
            Map.entry("\\theta", "θ"),
            Map.entry("\\iota", "ι"),
            Map.entry("\\kappa", "κ"),
            Map.entry("\\lambda", "λ"),
            Map.entry("\\mu", "μ"),
            Map.entry("\\nu", "ν"),
            Map.entry("\\xi", "ξ"),
            Map.entry("\\pi", "π"),
            Map.entry("\\rho", "ρ"),
            Map.entry("\\sigma", "σ"),
            Map.entry("\\tau", "τ"),
            Map.entry("\\upsilon", "υ"),
            Map.entry("\\phi", "φ"),
            Map.entry("\\chi", "χ"),
            Map.entry("\\psi", "ψ"),
            Map.entry("\\omega", "ω"),
            Map.entry("\\varepsilon", "ε"),
            Map.entry("\\vartheta", "ϑ"),
            Map.entry("\\varphi", "φ"),
            Map.entry("\\varpi", "ϖ"),
            Map.entry("\\varrho", "ϱ"),
            Map.entry("\\varsigma", "ς"),
            Map.entry("\\Gamma", "Γ"),
            Map.entry("\\Delta", "Δ"),
            Map.entry("\\Theta", "Θ"),
            Map.entry("\\Lambda", "Λ"),
            Map.entry("\\Xi", "Ξ"),
            Map.entry("\\Pi", "Π"),
            Map.entry("\\Sigma", "Σ"),
            Map.entry("\\Upsilon", "Υ"),
            Map.entry("\\Phi", "Φ"),
            Map.entry("\\Psi", "Ψ"),
            Map.entry("\\Omega", "Ω"),
            Map.entry("\\circ", "°"),
            Map.entry("\\degree", "°"),
            Map.entry("\\to", "→"),
            Map.entry("\\Rightarrow", "⇒"),
            Map.entry("\\Leftarrow", "⇐"),
            Map.entry("\\leftrightarrow", "↔"),
            Map.entry("\\Leftrightarrow", "⇔"),
            Map.entry("\\rightleftharpoons", "⇌"),
            Map.entry("\\uparrow", "↑"),
            Map.entry("\\downarrow", "↓"),
            Map.entry("\\ne", "≠"),
            Map.entry("\\le", "≤"),
            Map.entry("\\ge", "≥"),
            Map.entry("\\sim", "∼"),
            Map.entry("\\simeq", "≃"),
            Map.entry("\\equiv", "≡"),
            Map.entry("\\propto", "∝"),
            Map.entry("\\partial", "∂"),
            Map.entry("\\nabla", "∇"),
            Map.entry("\\angle", "∠"),
            Map.entry("\\perp", "⊥"),
            Map.entry("\\parallel", "∥"),
            Map.entry("\\cdots", "⋯"),
            Map.entry("\\ldots", "…"),
            Map.entry("\\dots", "…"),
            Map.entry("\\prime", "′"),
            Map.entry("\\in", "∈"),
            Map.entry("\\notin", "∉"),
            Map.entry("\\cup", "∪"),
            Map.entry("\\cap", "∩"),
            Map.entry("\\subset", "⊂"),
            Map.entry("\\subseteq", "⊆"),
            Map.entry("\\emptyset", "∅"),
            Map.entry("\\forall", "∀"),
            Map.entry("\\exists", "∃"),
            Map.entry("\\neg", "¬"),
            Map.entry("\\therefore", "∴"),
            Map.entry("\\because", "∵"),
            Map.entry("\\triangle", "△"),
            Map.entry("\\square", "□"),
            Map.entry("\\ohm", "Ω"),
            Map.entry("\\hbar", "ℏ"),
            Map.entry("\\ell", "ℓ"),
            Map.entry("\\left", ""),
            Map.entry("\\right", ""),
            Map.entry("\\langle", "⟨"),
            Map.entry("\\rangle", "⟩"),
            Map.entry("\\|", "‖"),
            Map.entry("\\{", "{"),
            Map.entry("\\}", "}"),
            Map.entry("\\Box", "□"),
            Map.entry("\\longrightarrow", "⟶"),
            Map.entry("\\longleftarrow", "⟵"),
            Map.entry("\\_", "_"),
            Map.entry("\\star", "⋆"),
            Map.entry("\\dagger", "†"),
            Map.entry("\\bullet", "•"),
            Map.entry("\\quad", "\u2003"),
            Map.entry("\\qquad", "\u2003\u2003"),
            // Spacing and escaped characters.
            Map.entry("\\,", "\u2009"),
            Map.entry("\\;", " "),
            Map.entry("\\!", ""),
            Map.entry("\\%", "%")
    );

    /** Symbols that read as letters (Greek, ℏ, ℓ, ∂, ∇): a space written after them is not printed. */
    private static final java.util.Set<String> LETTER_LIKE = SYMBOL_MACROS.keySet().stream()
            .filter(macro -> {
                String symbol = SYMBOL_MACROS.get(macro);
                return symbol.length() == 1 && (Character.isLetter(symbol.charAt(0)) || "∂∇".indexOf(symbol.charAt(0)) >= 0);
            })
            .collect(java.util.stream.Collectors.toUnmodifiableSet());

    /** Accents written over their argument, as Unicode combining marks: \\vec{E} → E⃗, \\hat{n} → n̂,
     * \\overline{AB} → A̅B̅ (the overline on every character, so it spans the whole argument). */
    private static final Map<String, Character> ACCENTS = Map.of(
            "\\vec", '\u20D7', "\\hat", '\u0302', "\\bar", '\u0305', "\\overline", '\u0305',
            "\\dot", '\u0307', "\\ddot", '\u0308', "\\tilde", '\u0303', "\\widehat", '\u0302',
            "\\overrightarrow", '\u20D7');
    private static final java.util.Set<String> ACCENT_ON_EVERY_CHARACTER = java.util.Set.of("\\overline", "\\bar");

    /** \\mathbb{R} → ℝ and friends. */
    private static final Map<Character, String> BLACKBOARD = Map.of(
            'R', "ℝ", 'N', "ℕ", 'Z', "ℤ", 'Q', "ℚ", 'C', "ℂ", 'P', "ℙ", 'H', "ℍ");

    /** Function names set upright, followed by a thin space when an argument follows directly (\\cos\\theta → cos θ). */
    private static final java.util.Set<String> FUNCTIONS = java.util.Set.of(
            "sin", "cos", "tan", "cot", "sec", "csc", "sinh", "cosh", "tanh", "coth", "arcsin", "arccos", "arctan",
            "log", "ln", "lg", "exp", "max", "min", "det", "deg", "dim", "ker", "gcd", "arg", "sup", "inf", "mod");

    /** Commands whose braced argument is ordinary text — {@code \text{CO}_2} is "CO" with a subscript 2. */
    private static final List<String> TEXT_COMMANDS = List.of("\\text", "\\mathrm", "\\textrm", "\\mathbf",
            "\\textbf", "\\mathit", "\\textit", "\\operatorname");

    // No single Unicode character exists for a 5th root or higher — writing a small index before
    // a bare √ (e.g. "5√81") as plain text is genuinely ambiguous (reads like "5 times √81"), so
    // those stay on the image path.
    private static final Map<Integer, String> ROOT_SYMBOLS = Map.of(2, "√", 3, "∛", 4, "∜");

    public enum ScriptType { NORMAL, SUPERSCRIPT, SUBSCRIPT }

    public record Run(String text, ScriptType scriptType) {
    }

    private SimpleMathText() {
    }

    /** The command at {@code idx}: a backslash and its letters, or a backslash and one other character. */
    private static String commandName(String s, int idx) {
        int end = idx + 1;
        while (end < s.length() && Character.isLetter(s.charAt(end))) {
            end++;
        }
        if (end == idx + 1 && end < s.length()) {
            end++;
        }
        return s.substring(idx, end);
    }

    /**
     * Repairs commands whose backslash was read as a JSON escape when the AI's answer was decoded —
     * "\\text" arriving as a tab followed by "ext", "\\frac" as a form feed and "rac", and so on. Only
     * these exact shapes are repaired; a real tab or line break elsewhere is left alone.
     */
    static String repairEscapedCommands(String latex) {
        return latex.replace("\text{", "\\text{").replace("\textbf{", "\\textbf{").replace("\times", "\\times")
                .replace("\tau", "\\tau").replace("\theta", "\\theta").replace("\tan", "\\tan")
                .replace("\frac{", "\\frac{").replace("\beta", "\\beta").replace("\bar{", "\\bar{")
                .replace("\right", "\\right").replace("\rho", "\\rho")
                .replace("\nabla", "\\nabla").replace("\neq", "\\neq");
    }

    /** Empty return means "not simple" — the content needs real 2D layout (or is malformed). */
    public static Optional<List<Run>> tryConvert(String latex) {
        latex = repairEscapedCommands(latex);
        List<Run> runs = new ArrayList<>();
        StringBuilder plain = new StringBuilder();
        int i = 0;
        int n = latex.length();

        while (i < n) {
            char c = latex.charAt(i);

            if (c == '_' && i + 1 < n && latex.charAt(i + 1) == '_') {
                // A fill-in blank (______) written inside math — print it as it is.
                while (i < n && latex.charAt(i) == '_') {
                    plain.append('_');
                    i++;
                }
                continue;
            }

            if (c == '^' || c == '_') {
                ScriptType scriptType = c == '^' ? ScriptType.SUPERSCRIPT : ScriptType.SUBSCRIPT;
                i++;
                if (i >= n) {
                    return Optional.empty();
                }
                String content;
                if (latex.charAt(i) == '{') {
                    int close = matchingBrace(latex, i);
                    if (close < 0) {
                        return Optional.empty();
                    }
                    content = latex.substring(i + 1, close);
                    i = close + 1;
                } else if (latex.charAt(i) == '\\') {
                    // A command as the script (25^\\circ): the whole command name, not just its backslash.
                    int end = i + 1;
                    while (end < n && Character.isLetter(latex.charAt(end))) {
                        end++;
                    }
                    if (end == i + 1 && end < n) {
                        end++; // a one-character command like \\,
                    } else if (end < n && latex.charAt(end) == '{') {
                        int close = matchingBrace(latex, end); // its argument too: ^\\text{o}
                        if (close < 0) {
                            return Optional.empty();
                        }
                        end = close + 1;
                    }
                    content = latex.substring(i, end);
                    i = end;
                } else {
                    content = String.valueOf(latex.charAt(i));
                    i++;
                }
                String resolvedContent = resolveScriptContent(content);
                if (resolvedContent == null) {
                    return Optional.empty();
                }
                flushPlain(runs, plain);
                runs.add(new Run(resolvedContent, scriptType));
                continue;
            }

            if (c == '\\' && latex.regionMatches(i, "\\frac", 0, 5)) {
                if (i + 5 >= n || latex.charAt(i + 5) != '{') {
                    return Optional.empty();
                }
                int closeNumerator = matchingBrace(latex, i + 5);
                if (closeNumerator < 0 || closeNumerator + 1 >= n || latex.charAt(closeNumerator + 1) != '{') {
                    return Optional.empty();
                }
                int openDenominator = closeNumerator + 1;
                int closeDenominator = matchingBrace(latex, openDenominator);
                if (closeDenominator < 0) {
                    return Optional.empty();
                }
                String numerator = latex.substring(i + 6, closeNumerator);
                String denominator = latex.substring(openDenominator + 1, closeDenominator);
                Optional<List<Run>> numeratorRuns = tryConvert(numerator);
                Optional<List<Run>> denominatorRuns = tryConvert(denominator);
                if (numeratorRuns.isEmpty() || denominatorRuns.isEmpty()) {
                    return Optional.empty();
                }

                flushPlain(runs, plain);
                // Plain slash notation, parenthesizing either side only if it has more than one
                // top-level term — "(a+b)/(c+d)" is exactly as unambiguous in plain text as a
                // drawn fraction bar, same reasoning as the \sqrt parenthesization above.
                if (hasTopLevelAdditiveOperator(numerator)) {
                    plain.append('(');
                    flushPlain(runs, plain);
                    runs.addAll(numeratorRuns.get());
                    plain.append(')');
                } else {
                    flushPlain(runs, plain);
                    runs.addAll(numeratorRuns.get());
                }
                plain.append('/');
                if (hasTopLevelAdditiveOperator(denominator)) {
                    plain.append('(');
                    flushPlain(runs, plain);
                    runs.addAll(denominatorRuns.get());
                    plain.append(')');
                } else {
                    flushPlain(runs, plain);
                    runs.addAll(denominatorRuns.get());
                }
                i = closeDenominator + 1;
                continue;
            }

            if (c == '\\' && latex.regionMatches(i, "\\sqrt", 0, 5)) {
                int cursor = i + 5;
                int rootIndex = 2;
                if (cursor < n && latex.charAt(cursor) == '[') {
                    int closeBracket = latex.indexOf(']', cursor);
                    if (closeBracket < 0) {
                        return Optional.empty();
                    }
                    try {
                        rootIndex = Integer.parseInt(latex.substring(cursor + 1, closeBracket));
                    } catch (NumberFormatException e) {
                        return Optional.empty();
                    }
                    cursor = closeBracket + 1;
                }
                String rootSymbol = ROOT_SYMBOLS.get(rootIndex);
                if (rootSymbol == null || cursor >= n || latex.charAt(cursor) != '{') {
                    return Optional.empty();
                }
                int close = matchingBrace(latex, cursor);
                if (close < 0) {
                    return Optional.empty();
                }
                String radicand = latex.substring(cursor + 1, close);
                Optional<List<Run>> radicandRuns = tryConvert(radicand);
                if (radicandRuns.isEmpty()) {
                    return Optional.empty();
                }

                flushPlain(runs, plain);
                boolean needsParens = hasTopLevelAdditiveOperator(radicand);
                plain.append(rootSymbol);
                if (needsParens) {
                    plain.append('(');
                }
                flushPlain(runs, plain);
                runs.addAll(radicandRuns.get());
                if (needsParens) {
                    plain.append(')');
                }
                i = close + 1;
                continue;
            }

            if (c == '\\') {
                String name = commandName(latex, i);
                Character accent = ACCENTS.get(name);
                if (accent != null || "\\mathbb".equals(name)) {
                    int open = i + name.length();
                    String argument;
                    int next;
                    if (open < n && latex.charAt(open) == '{') {
                        int close = matchingBrace(latex, open);
                        if (close < 0) {
                            return Optional.empty();
                        }
                        argument = latex.substring(open + 1, close);
                        next = close + 1;
                    } else if (open < n) {
                        argument = String.valueOf(latex.charAt(open));
                        next = open + 1;
                    } else {
                        return Optional.empty();
                    }
                    String text = replaceSymbolMacros(argument);
                    if (text == null || text.isEmpty()) {
                        return Optional.empty();
                    }
                    if (accent == null) { // \\mathbb
                        StringBuilder bb = new StringBuilder();
                        for (char ch : text.toCharArray()) {
                            bb.append(BLACKBOARD.getOrDefault(ch, String.valueOf(ch)));
                        }
                        plain.append(bb);
                    } else if (ACCENT_ON_EVERY_CHARACTER.contains(name)) {
                        for (char ch : text.toCharArray()) {
                            plain.append(ch).append(accent);
                        }
                    } else {
                        plain.append(text).append(accent);
                    }
                    i = next;
                    continue;
                }
                if (name.length() > 1 && FUNCTIONS.contains(name.substring(1))) {
                    plain.append(name.substring(1));
                    i += name.length();
                    while (i < n && latex.charAt(i) == ' ') {
                        i++;
                    }
                    if (i < n && (Character.isLetterOrDigit(latex.charAt(i)) || latex.charAt(i) == '\\')) {
                        plain.append('\u2009');
                    }
                    continue;
                }
                String textCommand = matchTextCommand(latex, i);
                if (textCommand != null) {
                    int open = i + textCommand.length();
                    int close = matchingBrace(latex, open);
                    if (close < 0) {
                        return Optional.empty();
                    }
                    Optional<List<Run>> inner = tryConvert(latex.substring(open + 1, close));
                    if (inner.isEmpty()) {
                        return Optional.empty();
                    }
                    flushPlain(runs, plain);
                    runs.addAll(inner.get());
                    i = close + 1;
                    continue;
                }
                String macro = matchSymbolMacro(latex, i);
                if (macro == null) {
                    return Optional.empty();
                }
                plain.append(SYMBOL_MACROS.get(macro));
                i += macro.length();
                // The space after a letter-symbol only ends the command name: "\\Delta H" is ΔH
                // (a space before an operator, "\\theta = 1", stays).
                if (LETTER_LIKE.contains(macro) && i + 1 < n && latex.charAt(i) == ' '
                        && Character.isLetterOrDigit(latex.charAt(i + 1))) {
                    i++;
                }
                continue;
            }

            if (c == '{') {
                // A plain group, e.g. {\\lambda} N — its content as it is.
                int close = matchingBrace(latex, i);
                if (close < 0) {
                    return Optional.empty();
                }
                Optional<List<Run>> inner = tryConvert(latex.substring(i + 1, close));
                if (inner.isEmpty()) {
                    return Optional.empty();
                }
                flushPlain(runs, plain);
                runs.addAll(inner.get());
                i = close + 1;
                continue;
            }
            if (c == '}') {
                return Optional.empty();
            }

            plain.append(c);
            i++;
        }

        flushPlain(runs, plain);
        return Optional.of(runs);
    }

    private static void flushPlain(List<Run> runs, StringBuilder plain) {
        if (!plain.isEmpty()) {
            runs.add(new Run(plain.toString(), ScriptType.NORMAL));
            plain.setLength(0);
        }
    }

    /** True if {@code s} has a top-level {@code +}/{@code -} (i.e. more than one term) — brace-nested
     * content (an inner exponent's or nested root's own braces) doesn't count, since that's already
     * a single grouped unit as far as the radicand's own structure is concerned. */
    private static boolean hasTopLevelAdditiveOperator(String s) {
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
            } else if (depth == 0 && (c == '+' || c == '-')) {
                return true;
            }
        }
        return false;
    }

    /**
     * Resolves a {@code ^}/{@code _} group's content to flat text, exactly as written in the
     * manuscript — no algebraic rewriting (a unit-fraction exponent like {@code 81^{1/5}} stays
     * "81" with a superscript "1/5", it does NOT get reinterpreted as a 5th root — that's a
     * different expression to a reader even though it's the same value, and this renderer's job
     * is to reproduce what's on the page, not what it's equivalent to). A single flat {@code
     * \frac{A}{B}} becomes "A/B" using an ordinary slash; anything with further nested LaTeX
     * (inside the fraction, or any other command) still isn't flattenable and falls back to image.
     */
    private static String resolveScriptContent(String content) {
        if (!containsLatexControlChar(content)) {
            return content;
        }
        String withSymbols = replaceSymbolMacros(content);
        if (withSymbols != null) {
            return withSymbols; // e.g. x^{\\alpha} or 10^{-3}\\,\\Omega — only symbols, no further structure
        }
        if (content.startsWith("\\frac{")) {
            int openNumerator = 5;
            int closeNumerator = matchingBrace(content, openNumerator);
            if (closeNumerator < 0 || closeNumerator + 1 >= content.length()
                    || content.charAt(closeNumerator + 1) != '{') {
                return null;
            }
            int openDenominator = closeNumerator + 1;
            int closeDenominator = matchingBrace(content, openDenominator);
            if (closeDenominator != content.length() - 1) {
                return null;
            }
            String numerator = content.substring(openNumerator + 1, closeNumerator);
            String denominator = content.substring(openDenominator + 1, closeDenominator);
            if (containsLatexControlChar(numerator) || containsLatexControlChar(denominator)) {
                return null;
            }
            return numerator + "/" + denominator;
        }
        return null;
    }

    private static boolean containsLatexControlChar(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' || c == '^' || c == '_' || c == '{' || c == '}') {
                return true;
            }
        }
        return false;
    }

    private static int matchingBrace(String s, int openIdx) {
        int depth = 0;
        for (int i = openIdx; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return i;
                }
            }
        }
        return -1;
    }

    /** {@code s} with its symbol commands (and {@code \text{…}}-style wrappers) replaced — null if it
     * has anything else that needs layout (scripts, fractions, unknown commands). */
    private static String replaceSymbolMacros(String s) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '\\') {
                String textCommand = matchTextCommand(s, i);
                if (textCommand != null) {
                    int open = i + textCommand.length();
                    int close = matchingBrace(s, open);
                    String inner = close < 0 ? null : replaceSymbolMacros(s.substring(open + 1, close));
                    if (inner == null) {
                        return null;
                    }
                    out.append(inner);
                    i = close + 1;
                    continue;
                }
                String macro = matchSymbolMacro(s, i);
                if (macro == null) {
                    return null;
                }
                out.append(SYMBOL_MACROS.get(macro));
                i += macro.length();
                continue;
            }
            if (c == '^' || c == '_' || c == '{' || c == '}') {
                return null;
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }

    /** The {@code \text}-style command starting at {@code idx} and followed by its opening brace, or null. */
    private static String matchTextCommand(String s, int idx) {
        for (String command : TEXT_COMMANDS) {
            int end = idx + command.length();
            if (s.regionMatches(idx, command, 0, command.length()) && end < s.length() && s.charAt(end) == '{') {
                return command;
            }
        }
        return null;
    }

    private static String matchSymbolMacro(String s, int idx) {
        String best = null;
        for (String macro : SYMBOL_MACROS.keySet()) {
            if (s.regionMatches(idx, macro, 0, macro.length())) {
                int end = idx + macro.length();
                // Guard against matching a prefix of a longer, unknown command (e.g. \leqslant) —
                // a command made of letters must end where the letters end.
                boolean letterCommand = Character.isLetter(macro.charAt(macro.length() - 1));
                if (!letterCommand || end >= s.length() || !Character.isLetter(s.charAt(end))) {
                    if (best == null || macro.length() > best.length()) {
                        best = macro;
                    }
                }
            }
        }
        return best;
    }
}
