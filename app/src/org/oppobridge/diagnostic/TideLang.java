package org.oppobridge.diagnostic;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.Locale;

/**
 * Minimal runtime localisation (Simplified Chinese / English) for the programmatic UI.
 * Strings are written as pick(zh, en) pairs at each call site, so a missing translation cannot
 * silently fall back to a raw key. Language preference values: system / zh / en.
 */
final class TideLang {
    static final String PREFS = "tidecross_ui_prefs";
    static final String KEY_LANGUAGE = "language";
    static final String SYSTEM = "system";
    static final String ZH = "zh";
    static final String EN = "en";

    private static volatile boolean english = false;

    private TideLang() {
    }

    /** Pure policy: resolve the effective language from the preference + system language. */
    static String resolve(String pref, String systemLanguage) {
        if (EN.equals(pref)) return EN;
        if (ZH.equals(pref)) return ZH;
        if (systemLanguage != null) {
            String l = systemLanguage.toLowerCase(Locale.ROOT);
            if (l.startsWith("en")) return EN;
            if (l.startsWith("zh")) return ZH;
        }
        return ZH;
    }

    static void init(Context context) {
        String pref = SYSTEM;
        String systemLanguage = null;
        try {
            if (context != null) {
                SharedPreferences p = context.getApplicationContext()
                        .getSharedPreferences(PREFS, Context.MODE_PRIVATE);
                pref = p.getString(KEY_LANGUAGE, SYSTEM);
            }
            Locale locale = Locale.getDefault();
            if (locale != null) systemLanguage = locale.getLanguage();
        } catch (Throwable ignored) {
        }
        english = EN.equals(resolve(pref, systemLanguage));
    }

    static boolean english() {
        return english;
    }

    static String pick(String zh, String en) {
        return english ? en : zh;
    }

    static String languagePref(Context context) {
        if (context == null) return SYSTEM;
        try {
            return context.getApplicationContext()
                    .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_LANGUAGE, SYSTEM);
        } catch (Throwable ignored) {
            return SYSTEM;
        }
    }

    static void setLanguage(Context context, String pref) {
        if (context != null) {
            context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_LANGUAGE, pref == null ? SYSTEM : pref).apply();
        }
        init(context);
    }
}
