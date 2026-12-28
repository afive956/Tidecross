package org.oppobridge.diagnostic;

import android.os.SystemClock;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.Set;

/**
 * Reads the module's own SharedPreferences directly inside hooked processes.
 *
 * LSPosed's XSharedPreferences is backed by its file service, so the switch values stay readable
 * even when the companion app process is not running (for example after a force-stop / one-tap
 * cleanup). Only keys that are actually present in the file are returned; a missing key or an
 * unavailable legacy API returns null so callers can fall back to the ContentProvider exactly as
 * before. Read-only: hooked processes never write these preferences.
 */
final class TideModulePrefs {
    private static final String MODULE_PACKAGE = "io.github.afive956.tidecross";
    private static final String PREFS_NAME = BridgeProvider.PREFS;
    private static final long RELOAD_MS = 2000L;
    private static final Object LOCK = new Object();

    private static Object preferences;
    private static boolean unavailable;
    private static long lastReloadElapsed;

    private TideModulePrefs() {
    }

    private static Object obtain() {
        long now = SystemClock.elapsedRealtime();
        Object current = preferences;
        if (current != null) {
            if (now - lastReloadElapsed >= RELOAD_MS) {
                lastReloadElapsed = now;
                try {
                    current.getClass().getMethod("reload").invoke(current);
                } catch (Throwable ignored) {
                }
            }
            return current;
        }
        if (unavailable) return null;
        synchronized (LOCK) {
            if (preferences != null) return preferences;
            if (unavailable) return null;
            try {
                ClassLoader loader = TideModulePrefs.class.getClassLoader();
                Class<?> type = Class.forName(
                        "de.robv.android.xposed.XSharedPreferences", true, loader);
                Constructor<?> constructor = type.getConstructor(String.class, String.class);
                preferences = constructor.newInstance(MODULE_PACKAGE, PREFS_NAME);
                lastReloadElapsed = SystemClock.elapsedRealtime();
                return preferences;
            } catch (Throwable error) {
                unavailable = true;
                return null;
            }
        }
    }

    /** Returns null when the key cannot be read directly, so the caller can use the provider. */
    static Boolean readBoolean(String key) {
        Object p = obtain();
        if (p == null) return null;
        try {
            if (!Boolean.TRUE.equals(
                    p.getClass().getMethod("contains", String.class).invoke(p, key))) {
                return null;
            }
            Object value = p.getClass().getMethod("getBoolean", String.class, boolean.class)
                    .invoke(p, key, false);
            return value instanceof Boolean ? (Boolean) value : null;
        } catch (Throwable error) {
            return null;
        }
    }

    /** Returns null when the key cannot be read directly, so the caller can use the provider. */
    @SuppressWarnings("unchecked")
    static Set<String> readStringSet(String key) {
        Object p = obtain();
        if (p == null) return null;
        try {
            if (!Boolean.TRUE.equals(
                    p.getClass().getMethod("contains", String.class).invoke(p, key))) {
                return null;
            }
            Object value = p.getClass().getMethod("getStringSet", String.class, Set.class)
                    .invoke(p, key, Collections.emptySet());
            return value instanceof Set ? (Set<String>) value : null;
        } catch (Throwable error) {
            return null;
        }
    }
}
