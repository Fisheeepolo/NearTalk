package app.neartalk;

import org.junit.Test;
import java.util.Locale;
import static org.junit.Assert.*;

public class SpeechLocaleTest {
    private static Locale locale(String tag) {
        return Locale.forLanguageTag(tag);
    }

    @Test public void everyChatLanguageHasAMatchingLocale() {
        for (String tag : Wire.LANGS) {
            Locale preferred = SpeechLocale.forTag(tag);
            assertFalse(tag, preferred.getLanguage().isEmpty());
            assertTrue(tag, SpeechLocale.match(preferred, locale(tag)) >= 0);
            assertTrue(tag, SpeechLocale.match(preferred, preferred) > 0);
            assertTrue(tag, SpeechLocale.match(preferred, Locale.ROOT) < 0);
        }
        assertEquals(Locale.US, SpeechLocale.forTag("en"));
        assertEquals(Locale.CHINA, SpeechLocale.forTag("zh-Hans"));
        assertEquals(Locale.TAIWAN, SpeechLocale.forTag("zh-Hant"));
        assertEquals(locale("es-ES"), SpeechLocale.forTag("es"));
        assertEquals(locale("pt-BR"), SpeechLocale.forTag("pt"));
    }

    @Test public void regionFallbackStaysWithinLanguage() {
        Locale en = SpeechLocale.forTag("en");
        assertTrue(SpeechLocale.match(en, Locale.US) > SpeechLocale.match(en, Locale.UK));
        assertTrue(SpeechLocale.match(en, Locale.UK) >= 0);
        assertTrue(SpeechLocale.match(en, Locale.ENGLISH) >= 0);
        assertEquals(-1, SpeechLocale.match(en, Locale.FRENCH));
        assertEquals(-1, SpeechLocale.match(en, null));
        assertEquals(-1, SpeechLocale.match(null, en));
        assertEquals(Locale.ROOT, SpeechLocale.forTag(null));
        assertEquals(Locale.ROOT, SpeechLocale.forTag(""));
        assertEquals(Locale.ROOT, SpeechLocale.forTag("invalid"));
        assertEquals(-1, SpeechLocale.match(Locale.ROOT, Locale.ROOT));
    }

    @Test public void chineseScriptsAndGenericMandarin() {
        Locale hans = SpeechLocale.forTag("zh-Hans"), hant = SpeechLocale.forTag("zh-Hant");
        for (String tag : new String[]{"zh-CN", "zh-Hans", "zh-SG", "cmn-Hans-CN"}) {
            assertTrue(tag, SpeechLocale.match(hans, locale(tag)) >= 0);
            assertEquals(tag, -1, SpeechLocale.match(hant, locale(tag)));
        }
        for (String tag : new String[]{"zh-TW", "zh-Hant", "zh-HK", "zh-MO", "cmn-Hant-TW"}) {
            assertTrue(tag, SpeechLocale.match(hant, locale(tag)) >= 0);
            assertEquals(tag, -1, SpeechLocale.match(hans, locale(tag)));
        }
        assertEquals(-1, SpeechLocale.match(hant, locale("yue-HK")));
        assertEquals(-1, SpeechLocale.match(hans, locale("zh-Latn")));
        assertTrue(SpeechLocale.match(hans, locale("cmn")) >= 0);
        assertTrue(SpeechLocale.match(hant, locale("zh")) >= 0);
        assertTrue(SpeechLocale.match(hant, locale("zh-TW")) > SpeechLocale.match(hant, locale("zh")));
    }

    @Test public void explicitCantoneseDoesNotSelectMandarin() {
        Locale yue = SpeechLocale.forTag("yue");
        assertEquals(locale("yue-HK"), yue);
        assertTrue(SpeechLocale.match(yue, locale("yue-Hant-HK")) >= 0);
        assertEquals(-1, SpeechLocale.match(yue, Locale.TAIWAN));
        assertEquals(-1, SpeechLocale.match(yue, locale("cmn")));
    }

    @Test public void selectsOnlyInstalledCompatibleLocales() {
        assertEquals(Locale.UK, SpeechLocale.installed(Locale.US, java.util.Arrays.asList("fr-FR",null,"en_GB")));
        assertEquals(Locale.US, SpeechLocale.installed(Locale.US, java.util.Arrays.asList("en-GB","en-US")));
        assertEquals(locale("cmn-CN"), SpeechLocale.installed(Locale.CHINA, java.util.Arrays.asList("zh-TW","cmn-CN")));
        assertNull(SpeechLocale.installed(Locale.TAIWAN, java.util.Arrays.asList("zh-CN","en")));
        assertNull(SpeechLocale.installed(locale("yue-HK"), java.util.Collections.singletonList("cmn-HK")));
        assertEquals(locale("tl-PH"), SpeechLocale.installed(locale("fil-PH"), java.util.Collections.singletonList("tl-PH")));
    }

    @Test public void androidLanguageAliases() {
        for (String[] pair : new String[][]{{"tl","fil-PH"}, {"tl","tl-PH"}, {"no","nb-NO"},
                {"no","no-NO"}, {"he","iw-IL"}, {"id","in-ID"}}) {
            assertTrue(pair[1], SpeechLocale.match(SpeechLocale.forTag(pair[0]), locale(pair[1])) >= 0);
        }
    }
}
