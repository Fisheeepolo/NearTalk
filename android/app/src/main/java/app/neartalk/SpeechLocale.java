package app.neartalk;

import java.util.Locale;

/** Regional defaults for Android recognition and playback. Wire tags stay unchanged. */
final class SpeechLocale {
    private SpeechLocale() {}

    static Locale forTag(String language) {
        if (language == null) return Locale.ROOT;
        String tag = switch (language) {
            case "zh-Hans" -> "zh-CN";
            case "zh-Hant" -> "zh-TW";
            // Explicit local speech preference, never a separate chat capability.
            case "yue" -> "yue-HK";
            case "en" -> "en-US";
            case "ja" -> "ja-JP";
            case "ko" -> "ko-KR";
            case "fr" -> "fr-FR";
            case "de" -> "de-DE";
            case "es" -> "es-ES";
            case "it" -> "it-IT";
            case "pt" -> "pt-BR";
            case "ru" -> "ru-RU";
            case "ar" -> "ar-SA";
            case "hi" -> "hi-IN";
            case "id" -> "id-ID";
            case "th" -> "th-TH";
            case "vi" -> "vi-VN";
            case "tr" -> "tr-TR";
            case "nl" -> "nl-NL";
            case "pl" -> "pl-PL";
            case "uk" -> "uk-UA";
            case "ms" -> "ms-MY";
            case "fa" -> "fa-IR";
            case "bn" -> "bn-BD";
            case "sv" -> "sv-SE";
            case "af" -> "af-ZA";
            case "sq" -> "sq-AL";
            case "be" -> "be-BY";
            case "bg" -> "bg-BG";
            case "ca" -> "ca-ES";
            case "hr" -> "hr-HR";
            case "cs" -> "cs-CZ";
            case "da" -> "da-DK";
            case "eo" -> "eo";
            case "et" -> "et-EE";
            case "fi" -> "fi-FI";
            case "gl" -> "gl-ES";
            case "ka" -> "ka-GE";
            case "el" -> "el-GR";
            case "gu" -> "gu-IN";
            case "ht" -> "ht-HT";
            case "he" -> "he-IL";
            case "hu" -> "hu-HU";
            case "is" -> "is-IS";
            case "ga" -> "ga-IE";
            case "kn" -> "kn-IN";
            case "lt" -> "lt-LT";
            case "lv" -> "lv-LV";
            case "mk" -> "mk-MK";
            case "mr" -> "mr-IN";
            case "mt" -> "mt-MT";
            case "no" -> "nb-NO";
            case "ro" -> "ro-RO";
            case "sk" -> "sk-SK";
            case "sl" -> "sl-SI";
            case "sw" -> "sw-KE";
            case "tl" -> "fil-PH";
            case "ta" -> "ta-IN";
            case "te" -> "te-IN";
            case "ur" -> "ur-PK";
            case "cy" -> "cy-GB";
            default -> "";
        };
        return tag.isEmpty() ? Locale.ROOT : Locale.forLanguageTag(tag);
    }

    private static String base(Locale locale) {
        return switch (locale.getLanguage()) {
            case "iw" -> "he";
            case "in" -> "id";
            case "tl" -> "fil";
            case "no" -> "nb";
            case "cmn" -> "zh";
            default -> locale.getLanguage();
        };
    }

    // Use a locale the offline recognizer actually reports, e.g. en-GB on a UK phone.
    static Locale installed(Locale requested, Iterable<String> tags) {
        int highest = -1;
        Locale selected = null;
        for (String tag : tags) {
            if (tag == null || tag.isEmpty()) continue;
            Locale candidate = Locale.forLanguageTag(tag.replace('_', '-'));
            if (requested.equals(candidate)) return candidate;
            int rank = match(requested, candidate);
            if (rank > highest) {
                highest = rank;
                selected = candidate;
            }
        }
        return selected;
    }

    // Prefer the requested accent. Avoid selecting a known conflicting Chinese script.
    static int match(Locale requested, Locale available) {
        if (requested == null || available == null || requested.getLanguage().isEmpty()
                || !base(requested).equals(base(available))) return -1;
        String country = available.getCountry();
        if ("zh".equals(base(requested))) {
            boolean traditional = "TW".equals(requested.getCountry());
            String script = available.getScript();
            if (!script.isEmpty() && !script.equals(traditional ? "Hant" : "Hans")) return -1;
            if (traditional && ("CN".equals(country) || "SG".equals(country))) return -1;
            if (!traditional && ("TW".equals(country) || "HK".equals(country) || "MO".equals(country))) return -1;
            if (requested.getCountry().equals(country)) return 3;
            if (!script.isEmpty()) return 2;
        }
        if (requested.getCountry().equals(country)) return 3;
        return country.isEmpty() ? 1 : 0;
    }
}
