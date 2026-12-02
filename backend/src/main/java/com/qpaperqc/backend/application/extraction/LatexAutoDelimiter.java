package com.qpaperqc.backend.application.extraction;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Wraps bare LaTeX (math the model forgot to delimit with {@code $...$}) so downstream
 * equation-image rendering doesn't treat it as plain text. See question-extractor.md §6.1.
 *
 * <p>The spec's token-classification rules have one genuine ambiguity: a token containing a
 * LaTeX control character ({@code \ ^ _ { }}) also satisfies TEXT's "punctuation outside the
 * allowed set" clause. Since the whole point of this normalizer is to catch bare LaTeX, the
 * LaTeX-control-character check is evaluated before TEXT's generic punctuation clause — see the
 * ordering in {@link #classify(String)}.
 */
public final class LatexAutoDelimiter {

    private static final String ALLOWED_PUNCTUATION = "+-*/=<>|,.;:!()";

    // A run of only underscores/whitespace inside $...$ isn't math — it's a fill-in-the-blank
    // marker the model mistakenly treated as an expression (the extraction prompt's MATH rule
    // doesn't cover blanks). Unwrap it back to plain text before normalize() runs, since
    // normalize() is a no-op once "$" is already present in the string.
    // Also matches LaTeX-escaped underscores ("$\\_\\_\\_$") — Gemini sometimes escapes the blank's
    // underscores inside math, which left "$______$" behind once normalised.
    private static final Pattern SPURIOUS_BLANK_MATH = Pattern.compile("\\$((?:\\\\?_|\\s)+)\\$");

    // A $...$ span containing only "^N" or "_N" (an exponent/subscript with no base) isn't valid
    // standalone LaTeX — e.g. Gemini splits "बाजू³" (Devanagari "side" + superscript 3) into text
    // "बाजू" plus a separate math span "$^3$", since it can't put the Devanagari base inside $...$
    // (excel-generator.md's equation renderer can't embed non-Latin scripts in the same image).
    // Rather than leave a bare, ungrounded "^3"/"_3" visible (or hand invalid LaTeX to the
    // renderer), convert it to the equivalent Unicode superscript/subscript digit(s) so it reads
    // correctly as plain text wherever it's displayed — screen or Excel.
    private static final Pattern BARE_SCRIPT_DIGITS = Pattern.compile("\\$\\s*([\\^_])\\{?(\\d+)}?\\s*\\$");
    private static final String SUPERSCRIPT_DIGITS = "⁰¹²³⁴⁵⁶⁷⁸⁹";
    private static final String SUBSCRIPT_DIGITS = "₀₁₂₃₄₅₆₇₈₉";

    private LatexAutoDelimiter() {
    }

    public static String stripSpuriousBlankMath(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        return SPURIOUS_BLANK_MATH.matcher(value).replaceAll(m -> Matcher.quoteReplacement(m.group(1).replace("\\", "")));
    }

    public static String convertBareScriptDigits(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        Matcher matcher = BARE_SCRIPT_DIGITS.matcher(value);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String table = "^".equals(matcher.group(1)) ? SUPERSCRIPT_DIGITS : SUBSCRIPT_DIGITS;
            StringBuilder converted = new StringBuilder();
            for (char c : matcher.group(2).toCharArray()) {
                converted.append(table.charAt(c - '0'));
            }
            matcher.appendReplacement(result, Matcher.quoteReplacement(converted.toString()));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    public enum TokenType {
        TEXT, MATH, WEAK
    }

    private record ClassifiedToken(String text, TokenType type, boolean strongSignal) {
    }

    public static String normalize(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        // Already delimited somewhere in the string — leave completely untouched (idempotent).
        if (value.contains("$") || value.contains("\\(")) {
            return value;
        }

        String[] rawTokens = value.split(" ");
        List<ClassifiedToken> tokens = new ArrayList<>();
        for (String raw : rawTokens) {
            tokens.add(classify(raw));
        }

        List<String> output = new ArrayList<>();
        int i = 0;
        while (i < tokens.size()) {
            ClassifiedToken token = tokens.get(i);
            if (token.type() == TokenType.TEXT) {
                output.add(token.text());
                i++;
                continue;
            }

            // Contiguous run of MATH/WEAK tokens.
            int start = i;
            while (i < tokens.size() && tokens.get(i).type() != TokenType.TEXT) {
                i++;
            }
            List<ClassifiedToken> run = tokens.subList(start, i);
            output.addAll(renderRun(run));
        }

        return String.join(" ", output);
    }

    private static List<String> renderRun(List<ClassifiedToken> run) {
        int leadStart = 0;
        while (leadStart < run.size() && run.get(leadStart).type() == TokenType.WEAK) {
            leadStart++;
        }
        int trailEndExclusive = run.size();
        while (trailEndExclusive > leadStart && run.get(trailEndExclusive - 1).type() == TokenType.WEAK) {
            trailEndExclusive--;
        }

        List<String> result = new ArrayList<>();
        for (int j = 0; j < leadStart; j++) {
            result.add(run.get(j).text());
        }

        List<ClassifiedToken> middle = run.subList(leadStart, trailEndExclusive);
        if (middle.isEmpty()) {
            for (int j = trailEndExclusive; j < run.size(); j++) {
                result.add(run.get(j).text());
            }
            return result;
        }

        boolean hasStrongSignal = middle.stream().anyMatch(ClassifiedToken::strongSignal);
        if (hasStrongSignal) {
            StringBuilder wrapped = new StringBuilder("$");
            for (int j = 0; j < middle.size(); j++) {
                if (j > 0) wrapped.append(' ');
                wrapped.append(middle.get(j).text());
            }
            wrapped.append('$');
            result.add(wrapped.toString());
        } else {
            for (ClassifiedToken t : middle) {
                result.add(t.text());
            }
        }

        for (int j = trailEndExclusive; j < run.size(); j++) {
            result.add(run.get(j).text());
        }
        return result;
    }

    private static ClassifiedToken classify(String token) {
        if (token.isEmpty()) {
            return new ClassifiedToken(token, TokenType.WEAK, false);
        }

        boolean hasLatexControlChar = token.chars().anyMatch(c -> c == '\\' || c == '^' || c == '_' || c == '{' || c == '}');
        if (hasLatexControlChar) {
            return new ClassifiedToken(token, TokenType.MATH, true);
        }

        boolean hasNonAscii = token.chars().anyMatch(c -> c > 127);
        if (hasNonAscii) {
            return new ClassifiedToken(token, TokenType.TEXT, false);
        }

        long latinLetterCount = token.chars().filter(Character::isLetter).count();
        if (latinLetterCount >= 2) {
            return new ClassifiedToken(token, TokenType.TEXT, false);
        }

        boolean isPureDigitRun = token.chars().allMatch(Character::isDigit);
        if (isPureDigitRun) {
            return new ClassifiedToken(token, TokenType.MATH, false);
        }

        boolean containsParens = token.indexOf('(') >= 0 || token.indexOf(')') >= 0;
        if (containsParens) {
            return new ClassifiedToken(token, TokenType.MATH, false);
        }

        boolean isSingleLatinLetter = latinLetterCount == 1 && token.length() == 1;
        if (isSingleLatinLetter) {
            return new ClassifiedToken(token, TokenType.MATH, false);
        }

        // Only actual punctuation characters count here — letters/digits are handled by the
        // rules above and must never reach this "unrecognized symbol" check.
        boolean hasDisallowedPunctuation = token.chars()
                .filter(c -> !Character.isLetterOrDigit(c))
                .anyMatch(c -> ALLOWED_PUNCTUATION.indexOf(c) < 0);
        if (hasDisallowedPunctuation) {
            return new ClassifiedToken(token, TokenType.TEXT, false);
        }

        return new ClassifiedToken(token, TokenType.WEAK, false);
    }
}
