package com.qpaperqc.backend.application.extraction;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFRichTextString;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Underlining captured at extraction as {@code <u>…</u>} (Gemini reads each page as an image and
 * marks underlined words — e.g. "The boy wants <u>something</u>. The underlined is a/an:"), since
 * a question about "the underlined word" is meaningless once the underline is lost.
 *
 * <p>Wherever text leaves the app the marker must never show literally: Excel gets real underline
 * formatting ({@link #writeCell}); PDF reports and the IDML typesetting file get plain text
 * ({@link #strip}) for now.
 */
public final class UnderlineMarkup {

    private static final Pattern UNDERLINE = Pattern.compile("<u>(.*?)</u>", Pattern.DOTALL);
    private static final Pattern MENTIONS_UNDERLINE = Pattern.compile(
            "underline|रेखांकित|خط\\s*کشیدہ|خط\\s*کشید", Pattern.CASE_INSENSITIVE);

    private UnderlineMarkup() {
    }

    public static boolean hasMarkup(String text) {
        return text != null && text.contains("<u>");
    }

    /** Whether the text talks about underlining ("the underlined word", "रेखांकित शब्द", …). */
    public static boolean mentionsUnderlining(String text) {
        return text != null && MENTIONS_UNDERLINE.matcher(text).find();
    }

    /** The text without the markers — for outputs that can't show underlining yet. */
    public static String strip(String text) {
        return text == null ? null : UNDERLINE.matcher(text).replaceAll("$1");
    }

    /** Writes {@code value} into the cell — with real underline formatting where it was marked. */
    public static void writeCell(Cell cell, String value, Workbook workbook) {
        if (!hasMarkup(value)) {
            cell.setCellValue(value == null ? "" : value);
            return;
        }
        StringBuilder plain = new StringBuilder();
        List<int[]> spans = new ArrayList<>();
        Matcher m = UNDERLINE.matcher(value);
        int last = 0;
        while (m.find()) {
            plain.append(value, last, m.start());
            int start = plain.length();
            plain.append(m.group(1));
            spans.add(new int[] {start, plain.length()});
            last = m.end();
        }
        plain.append(value.substring(last));

        XSSFRichTextString rich = new XSSFRichTextString(plain.toString());
        Font underline = workbook.createFont();
        underline.setUnderline(Font.U_SINGLE);
        for (int[] span : spans) {
            if (span[1] > span[0]) {
                rich.applyFont(span[0], span[1], underline);
            }
        }
        cell.setCellValue(rich);
    }
}
