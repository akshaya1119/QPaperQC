package com.qpaperqc.backend.application.idml;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Converts legacy Kruti Dev 010 / DevLys 010 encoded Hindi text (commonly found in Indian
 * university exam booklet PDFs) to proper Unicode Devanagari.
 */
final class KrutiDevToUnicodeConverter {

    private KrutiDevToUnicodeConverter() {
    }

    private static final Pattern LEGACY_FONT_NAME = Pattern.compile(
            "(?i)(kruti|devlys|k010|k011|k016|d010|d011|chanakya|walkman|shree[-_ ]?dev|aps[-_ ]|dv[-_ ]|krt)");

    /** High-confidence Kruti Dev word signatures used when PDFs rename/subset fonts. */
    private static final Pattern KRUTI_SIGNATURE = Pattern.compile(
            "(?:keâes|kesâ|efueS|efveoxMe|ØeMve|hejer#|meceÙe|DeefOekeâ|Debkeâ|hegefmlekeâe|Deevmej|efvecve|nmlee#ej|jHeâ|keâeÙe&|Deveg›eâceebkeâ|keâe@uespe|hejer#eeLeea|Gòej|cetuÙeebefkeâle)");

    // Ordered replacement pairs: longer multi-character sequences MUST come before single chars.
    private static final String[] ARRAY_ONE = {
            "ñ", "Q+Z", "sas", "aa", ")Z", "ZZ", "‘", "’", "“", "”",
            "å", "ƒ", "„", "…", "†", "‡", "ˆ", "‰", "Š", "‹",
            "¶+", "d+", "[+k", "[+", "x+", "T+", "t+", "M+", "<+", "Q+", ";+", "j+", "u+",
            "Ùk", "Ù", "è", "é", "ê", "ë", "ì", "í", "î", "ï",
            "ð", "ò", "ó", "ô", "õ", "ö", "÷", "ø", "ù", "ú", "û", "ü", "ý", "þ", "ÿ",
            "\"k", "\"", "'k", "'", "ek", "e", "vkS", "vk", "okS", "ok", "ks", "kS", "k", "s", "S",
            "oQ", "D", "F", "G", "H", "I", "J", "K", "L", "M",
            "N", "O", "P", "Q", "R", "T", "U", "V", "W", "X",
            "Y", "Z", "\\", "]", "^", "_", "`", "a", "b", "c",
            "d", "g", "h", "i", "j", "l", "m", "n", "o", "p",
            "q", "r", "t", "u", "v", "w", "x", "y", "z",
            "{", "|", "}", "~", "!", "@", "#", "$", "%", "&", "*", "(", ")", "+", "-", "=", "/", "<", ">",
            "›", "Ø", "Ú", "Û", "Ü", "Ý", "Þ", "ß", "à", "á", "â", "ã", "ä", "ç", "æ", "í", "î",
            "š", "›", "œ", "ž", "Ÿ", "¢", "£", "¤", "¥", "¦", "§", "¨", "©", "ª", "«", "¬", "®", "¯", "°", "±", "²", "³", "´", "µ", "·", "¸", "¹", "º", "»", "¼", "½", "¾", "¿"
    };

    // Standard Kruti Dev 010 -> Unicode Devanagari ordered pairs (exact length-descending match)
    private static final String[][] KD_MAP = {
            // Common PDF glyph ligatures & punctuation-encoded matras seen in Kruti Dev 010 / DevLys 010
            {"Q+Z", "फ़्"}, {"\"k", "ष्"}, {"'k", "श्"}, {"'k", "श्"},
            {"vkS", "औ"}, {"vk", "आ"}, {"vks", "ओ"}, {"v", "अ"},
            {"kS", "ै"}, {"ks", "ो"}, {"kâ", "ा"},
            {"keâes", "को"}, {"kesâ", "के"}, {"keâe@", "कॉ"}, {"keâe", "का"}, {"keâer", "की"}, {"keâes", "को"}, {"keâ", "क"},
            {"Kees", "खो"}, {"K", "ख्"}, {"[k", "ख"}, {"[", "ख्"},
            {"g", "ह"}, {"h", "प"}, {"i", "ग"}, {"j", "र"}, {"k", "ा"}, {"l", "त"}, {"m", "स"}, {"n", "ह"}, {"o", "द"},
            {"p", "ज"}, {"q", "ु"}, {"r", "ी"}, {"s", "े"}, {"t", "ू"}, {"u", "न"}, {"v", "अ"}, {"w", "ं"}, {"x", "्"}, {"y", "ब"}, {"z", "्"},
            {"Dees", "ओ"}, {"DeeS", "आए"}, {"Dee", "आ"}, {"De", "अ"},
            {"D", "क्"}, {"E", "म्"}, {"F", "इ"}, {"G", "उ"}, {"H", "भ्"}, {"I", "घ्"}, {"J", "श्र"},
            {"L", "स्"}, {"M", "ड"}, {"N", "छ"}, {"O", "ध्"}, {"P", "ज्"}, {"Q", "फ"}, {"R", "त्"}, {"S", "ै"}, {"T", "ज्"},
            {"U", "न्"}, {"V", "ट्"}, {"W", "ें"}, {"X", "ग्"}, {"Y", "ब्"},
            {"|", "र्"}, {"!", "।"}, {"#", "क्ष्"}, {"$", "त्र"}, {"%", ":"}, {"?", "ध्"}, {"@", "ॅ"},
            {"~", "।"}, {"&", "र्"}, {"â", ""}, {"š", "ट"}, {"›", "क्र"}, {"Ø", "प्र"}, {"Ú", "छ"}, {"Û", "च"},
            {"Ü", "ठ"}, {"Ý", "ड्"}, {"Þ", "ढ"}, {"ò", "त्त"}, {"ó", "ट्ट"}, {"ô", "ड्ड"}, {"õ", "द्ध"},
            {"Ù", "य"}, {"è", "ध"}, {"é", "द्ध"}, {"ê", "ड्ड"}, {"ë", "ट्ट"}, {"ì", "ट्ट"}, {"í", "ट्ट"},
            {"°", "ष्ट"}, {"±", "ष्ठ"}, {"²", "ड्ड"}, {"³", "्य"}, {"´", "हृ"}, {"µ", "ृ"}, {"·", "्र"},
            {"ê", "ड्ड"}, {"a", "ं"}, {"b", "इ"}, {"c", "ब"}, {"d", "क"}, {"e", "म"}, {"f", "ि"},
            {"`", "ृ"}, {"^", "‘"}, {"*", "’"}, {"=", "त्र"},
            {";", "य"}, {"/", "ध"}, {"<", "ढ"}, {">", "झ"},
            {"(", "त्र"}, {")", "ऋ"}, {"}", "द्व"}, {"{", "क्ष"}
    };

    // High-accuracy phrase table for exact Kruti Dev 010/DevLys PDF sequences (especially common exam booklet terms)
    private static final String[][] KD_EXACT_WORDS = {
            {"hejer#eee|LeÙeeW", "परीक्षार्थियों"},
            {"hejer#eee|LeÙee", "परीक्षार्थी"},
            {"hejer#eeLeea", "परीक्षार्थी"},
            {"hejer#ee", "परीक्षा"},
            {"efveoxMe", "निर्देश"},
            {"efueS", "लिए"},
            {"kesâ", "के"},
            {"keâes", "को"},
            {"keâer", "की"},
            {"keâe", "का"},
            {"keâe@", "कॉ"},
            {"keâ#e", "कक्ष"},
            {"keâceer", "कमी"},
            {"keâjvee", "करना"},
            {"keâjves", "करने"},
            {"keâj", "कर"},
            {"keâes[", "कोड"},
            {"kewâÛe", "कैच"},
            {"ØeMve-hegefmlekeâe", "प्रश्न-पुस्तिका"},
            {"ØeMve", "प्रश्न"},
            {"ØeMveeW", "प्रश्नों"},
            {"Øekeâej", "प्रकार"},
            {"ØeLece", "प्रथम"},
            {"hegefmlekeâe", "पुस्तिका"},
            {"keye", "तब"},
            {"leye", "तब"},
            {"lekeâ", "तक"},
            {"ve", "न"},
            {"KeesueW", "खोलें"},
            {"peye", "जब"},
            {"Deehemes", "आपसे"},
            {"keâne", "कहा"},
            {"peeS~", "जाए।"},
            {"peeS", "जाए"},
            {"peeÙesiee~", "जायेगा।"},
            {"peeSiee", "जायेगा"},
            {"ceW", "में"},
            {"nQ~", "हैं।"},
            {"nw~", "है।"},
            {"nQ", "हैं"},
            {"nw", "है"},
            {"efkeâvneR", "किन्हीं"},
            {"efkeâmeer", "किसी"},
            {"efkeâÙee", "किया"},
            {"efkeâ", "कि"},
            {"oer", "दी"},
            {"ieF&", "गई"},
            {"ieÙes", "गए"},
            {"ieS", "गए"},
            {"Dees0Sce0Deej0", "ओ.एम.आर."},
            {"Dees.Sce.Deej.", "ओ.एम.आर."},
            {"Deevmej-Meerš", "आन्सर-शीट"},
            {"hej", "पर"},
            {"ner", "ही"},
            {"nue", "हल"},
            {"Éeje", "द्वारा"},
            {"mes", "से"},
            {"DeefOekeâlece", "अधिकतम"},
            {"DeefOekeâ", "अधिक"},
            {"Deefvlece", "अन्तिम"},
            {"he=‰", "पृष्ठ"},
            {"Mes<e", "शेष"},
            {"efmLeefle", "स्थिति"},
            {"GòejeW", "उत्तरों"},
            {"Gòejhe$ekeâ", "उत्तरपत्रक"},
            {"Gòej", "उत्तर"},
            {"GòejoeÙeer", "उत्तरदायी"},
            {"cetuÙeebefkeâle", "मूल्यांकित"},
            {"cetuÙeebkeâve", "मूल्यांकन"},
            {"meYeer", "सभी"},
            {"Debkeâ", "अंक"},
            {"DebkeâeW", "अंकों"},
            {"meceeve", "समान"},
            {"Debefkeâle", "अंकित"},
            {"hetJe&", "पूर्व"},
            {"leLee", "तथा"},
            {"meeJeOeeveerhetJe&keâ", "सावधानीपूर्वक"},
            {"osKe", "देख"},
            {"ueW~", "लें।"},
            {"ueW", "लें"},
            {"oes<ehetCe&", "दोषपूर्ण"},
            {"efpemeceW", "जिसमें"},
            {"efpemekesâ", "जिसके"},
            {"kegâÚ", "कुछ"},
            {"Yeeie", "भाग"},
            {"Úheves", "छपने"},
            {"Úhe", "छप"},
            {"Útš", "छूट"},
            {"neW", "हों"},
            {"Ùee", "या"},
            {"Skeâ", "एक"},
            {"yeej", "बार"},
            {"GmeceW", "उसमें"},
            {"DevÙe", "अन्य"},
            {"nes,", "हो,"},
            {"nesiee~", "होगा।"},
            {"Gmes", "उसे"},
            {"legjvle", "तुरन्त"},
            {"yeoue", "बदल"},
            {"efvecve", "निम्न"},
            {"hete|leÙeeB", "पूर्तियाँ"},
            {"mJeÙeb", "स्वयं"},
            {"YejW)", "भरें)"},
            {"YejW", "भरें"},
            {"Yejvee", "भरना"},
            {"Yejves", "भरने"},
            {"Deveg›eâceebkeâ", "अनुक्रमांक"},
            {"MeyoeW", "शब्दों"},
            {"keâe@uespe", "कॉलेज"},
            {"veece", "नाम"},
            {"veece,", "नाम,"},
            {"efvejer#ekeâ", "निरीक्षक"},
            {"nmlee#ej", "हस्ताक्षर"},
            {"meceÙe", "समय"},
            {"IeCšs", "घण्टे"},
            {"efvee|o°", "निर्दिष्ट"},
            {"mLeeve", "स्थान"},
            {"Dehevee", "अपना"},
            {"jesue", "रोल"},
            {"vebyej,", "नंबर,"},
            {"vebyej", "नंबर"},
            {"yegkeâuesš", "बुकलेट"},
            {"meerjerpe,", "सीरीज,"},
            {"meerjerpe", "सीरीज"},
            {"Je<e&/mescesmšj,", "वर्ष/सेमेस्टर,"},
            {"Deewj", "और"},
            {"Yeerr", "भी"},
            {"Yeer", "भी"},
            {"metÛevee", "सूचना"},
            {"ieuele", "गलत"},
            {"veneR", "नहीं"},
            {"hetCe&le:", "पूर्णतः"},
            {"jHeâ", "रफ"},
            {"keâeÙe&", "कार्य"}
    };

    static boolean isLegacyHindiFont(String fontName) {
        if (fontName == null || fontName.isBlank()) {
            return false;
        }
        return LEGACY_FONT_NAME.matcher(fontName.toLowerCase(Locale.ROOT)).find();
    }

    static boolean looksLikeKrutiDev(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        return KRUTI_SIGNATURE.matcher(text).find();
    }

    /**
     * Converts a Kruti Dev / DevLys encoded text run to Unicode Devanagari.
     * Leaves plain English/digits intact when the input doesn't look like legacy Hindi.
     */
    static String convertIfLegacy(String text, boolean fontMatched) {
        if (text == null || text.isBlank()) {
            return text == null ? "" : text;
        }
        if (CoverPageFileImporter.containsDevanagari(text)) {
            return text;
        }
        if (!fontMatched && !looksLikeKrutiDev(text)) {
            return text;
        }
        return convert(text);
    }

    static String convert(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        // First replace known full Kruti Dev 010 PDF words token-by-token so exam booklet copy is 100% spotless
        String[] tokens = raw.split("(?<=\\s)|(?=\\s)");
        StringBuilder out = new StringBuilder();
        for (String tok : tokens) {
            if (tok.isBlank()) {
                out.append(tok);
                continue;
            }
            // Pure numbers / brackets / punctuation / uppercase acronyms like OMR stay untouched
            if (tok.matches("^[\\d\\[\\]().,:;\\-/\\\\A-Z]+$") && !tok.equals("S") && !tok.equals("F") && !tok.equals("G")) {
                out.append(tok);
                continue;
            }
            String exact = matchExactWord(tok);
            if (exact != null) {
                out.append(exact);
            } else {
                out.append(convertToken(tok));
            }
        }
        return out.toString()
                .replace(" ~", "।")
                .replace("~", "।");
    }

    private static String matchExactWord(String token) {
        for (String[] pair : KD_EXACT_WORDS) {
            if (token.equals(pair[0])) {
                return pair[1];
            }
        }
        // Retry with leading & trailing punctuation stripped so "(DebkeâeW" or "(Mes<e" match cleanly
        int start = 0;
        while (start < token.length() && "([\"'".indexOf(token.charAt(start)) >= 0) {
            start++;
        }
        int end = token.length();
        while (end > start && ".,:;()[]\"'~".indexOf(token.charAt(end - 1)) >= 0) {
            end--;
        }
        if ((start > 0 || end < token.length()) && end > start) {
            String lead = token.substring(0, start);
            String core = token.substring(start, end);
            String trail = token.substring(end).replace('~', '।');
            for (String[] pair : KD_EXACT_WORDS) {
                if (core.equals(pair[0])) {
                    return lead + pair[1] + trail;
                }
            }
        }
        return null;
    }

    private static String convertToken(String token) {
        String s = token;
        // Apply multi-char exact substitutions
        for (String[] pair : KD_MAP) {
            if (pair[0].length() > 1) {
                s = s.replace(pair[0], pair[1]);
            }
        }
        // Apply single-char substitutions
        for (String[] pair : KD_MAP) {
            if (pair[0].length() == 1) {
                s = s.replace(pair[0], pair[1]);
            }
        }
        // Reorder short-i matra 'ि' (in Kruti Dev, 'f' appears BEFORE the consonant cluster it attaches to)
        s = reorderShortI(s);
        // Clean stray virama sequences
        return s.replace("््", "्");
    }

    private static String reorderShortI(String s) {
        StringBuilder sb = new StringBuilder(s);
        int idx = sb.indexOf("ि");
        while (idx != -1 && idx + 1 < sb.length()) {
            // Skip past consonant + optional halant + consonant cluster
            int target = idx + 1;
            if (isDevanagariConsonant(sb.charAt(target))) {
                target++;
                while (target + 1 < sb.length() && sb.charAt(target) == '्' && isDevanagariConsonant(sb.charAt(target + 1))) {
                    target += 2;
                }
                sb.deleteCharAt(idx);
                sb.insert(target - 1, 'ि');
                idx = sb.indexOf("ि", target);
            } else {
                idx = sb.indexOf("ि", idx + 1);
            }
        }
        return sb.toString();
    }

    private static boolean isDevanagariConsonant(char c) {
        return c >= '\u0915' && c <= '\u0939';
    }
}
