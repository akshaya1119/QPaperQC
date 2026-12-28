package com.qpaperqc.backend.application.idml;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KrutiDevToUnicodeConverterTest {

    @Test
    void convertsRealNp807KrutiDevHindiPhrasesToUnicode() {
        assertEquals("परीक्षार्थियों के लिए निर्देश :",
                KrutiDevToUnicodeConverter.convertIfLegacy("hejer#eee|LeÙeeW kesâ efueS efveoxMe :", false));
        assertEquals("रफ कार्य",
                KrutiDevToUnicodeConverter.convertIfLegacy("jHeâ keâeÙe&", false));
        assertEquals("अधिकतम अंक : 75",
                KrutiDevToUnicodeConverter.convertIfLegacy("DeefOekeâlece Debkeâ : 75", false));
        assertEquals("समय : 2 घण्टे",
                KrutiDevToUnicodeConverter.convertIfLegacy("meceÙe : 2 IeCšs", true));
        assertEquals("अनुक्रमांक (अंकों में)",
                KrutiDevToUnicodeConverter.convertIfLegacy("Deveg›eâceebkeâ (DebkeâeW ceW)", false));
        assertEquals("कॉलेज का नाम",
                KrutiDevToUnicodeConverter.convertIfLegacy("keâe@uespe keâe veece", false));
        assertEquals("कक्ष निरीक्षक के हस्ताक्षर",
                KrutiDevToUnicodeConverter.convertIfLegacy("keâ#e efvejer#ekeâ kesâ nmlee#ej", false));
    }

    @Test
    void leavesPlainEnglishAndAlreadyUnicodeTextUntouched() {
        String en = "Paper Code : B030602T";
        assertEquals(en, KrutiDevToUnicodeConverter.convertIfLegacy(en, false));

        String hi = "परीक्षार्थियों के लिए निर्देश";
        assertEquals(hi, KrutiDevToUnicodeConverter.convertIfLegacy(hi, true));

        assertTrue(KrutiDevToUnicodeConverter.isLegacyHindiFont("KrutiDev010"));
        assertTrue(KrutiDevToUnicodeConverter.isLegacyHindiFont("ABCDEF+DevLys-010-Bold"));
        assertFalse(KrutiDevToUnicodeConverter.isLegacyHindiFont("TimesNewRomanPSMT"));
    }
}
