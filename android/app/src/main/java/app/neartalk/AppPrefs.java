package app.neartalk;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import java.util.Arrays;
import java.util.Locale;

/** Stores UI language (12 languages), theme (light/dark/system), and online relay preferences. */
final class AppPrefs {
    static final String PREFS_NAME = "neartalk_v1_prefs";
    static final String KEY_UI_LANG = "ui_lang";
    static final String KEY_THEME = "theme_mode"; // system | light | dark
    static final String KEY_RELAY_ENABLED = "relay_enabled";
    static final String KEY_ONLINE_TRANS = "online_trans_enabled";
    static final String KEY_SERVER_BASE = "relay_server_base";

    static final String[] UI_LANGS = {
            "en", "zh-Hans", "zh-Hant", "ja", "ko", "es", "fr", "pt", "de", "ru", "id", "ar"
    };
    static final String[] UI_LANG_NAMES = {
            "English", "简体中文", "繁體中文", "日本語", "한국어", "Español",
            "Français", "Português", "Deutsch", "Русский", "Bahasa Indonesia", "العربية"
    };

    private AppPrefs() {}

    static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    static String uiLanguage(Context ctx) {
        String saved = prefs(ctx).getString(KEY_UI_LANG, "");
        if (Arrays.asList(UI_LANGS).contains(saved)) return saved;
        Locale loc = ctx.getResources().getConfiguration().getLocales().get(0);
        String lang = loc.getLanguage();
        if ("zh".equals(lang)) {
            return ("Hant".equals(loc.getScript()) || "TW".equals(loc.getCountry()) || "HK".equals(loc.getCountry()))
                    ? "zh-Hant" : "zh-Hans";
        }
        if ("in".equals(lang)) lang = "id";
        return Arrays.asList(UI_LANGS).contains(lang) ? lang : "en";
    }

    static void setUiLanguage(Context ctx, String tag) {
        prefs(ctx).edit().putString(KEY_UI_LANG, tag).apply();
    }

    static String themeMode(Context ctx) {
        String m = prefs(ctx).getString(KEY_THEME, "system");
        return ("light".equals(m) || "dark".equals(m)) ? m : "system";
    }

    static void setThemeMode(Context ctx, String mode) {
        prefs(ctx).edit().putString(KEY_THEME, mode).apply();
    }

    static boolean isDark(Context ctx) {
        String m = themeMode(ctx);
        if ("dark".equals(m)) return true;
        if ("light".equals(m)) return false;
        int night = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES;
    }

    static boolean relayEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_RELAY_ENABLED, true);
    }

    static void setRelayEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_RELAY_ENABLED, enabled).apply();
    }

    static boolean onlineTranslationEnabled(Context ctx) {
        return prefs(ctx).getBoolean(KEY_ONLINE_TRANS, true);
    }

    static void setOnlineTranslationEnabled(Context ctx, boolean enabled) {
        prefs(ctx).edit().putBoolean(KEY_ONLINE_TRANS, enabled).apply();
    }

    static String serverWebBase(Context ctx) {
        String saved = prefs(ctx).getString(KEY_SERVER_BASE, RelayInvite.DEFAULT_WEB_BASE);
        if (saved == null || saved.isBlank()) return RelayInvite.DEFAULT_WEB_BASE;
        String clean = saved.trim();
        while (clean.endsWith("/")) clean = clean.substring(0, clean.length() - 1);
        return clean;
    }

    static void setServerWebBase(Context ctx, String url) {
        prefs(ctx).edit().putString(KEY_SERVER_BASE, url == null ? RelayInvite.DEFAULT_WEB_BASE : url.trim()).apply();
    }

    static String apiBase(Context ctx) {
        return serverWebBase(ctx) + "/api";
    }

    static Locale localeForUiTag(String tag) {
        return switch (tag) {
            case "zh-Hans" -> Locale.SIMPLIFIED_CHINESE;
            case "zh-Hant" -> Locale.TRADITIONAL_CHINESE;
            case "id" -> new Locale("in");
            default -> Locale.forLanguageTag(tag);
        };
    }

    static Context applyOverrides(Context base) {
        String lang = uiLanguage(base);
        String theme = themeMode(base);
        Locale locale = localeForUiTag(lang);
        Locale.setDefault(locale);
        Configuration cfg = new Configuration(base.getResources().getConfiguration());
        cfg.setLocale(locale);
        cfg.setLayoutDirection(locale);
        if ("dark".equals(theme)) {
            cfg.uiMode = (cfg.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | Configuration.UI_MODE_NIGHT_YES;
        } else if ("light".equals(theme)) {
            cfg.uiMode = (cfg.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | Configuration.UI_MODE_NIGHT_NO;
        }
        return base.createConfigurationContext(cfg);
    }

    static String uiLanguageDisplay(String tag) {
        int i = Arrays.asList(UI_LANGS).indexOf(tag);
        return i < 0 ? tag : UI_LANG_NAMES[i];
    }
}
