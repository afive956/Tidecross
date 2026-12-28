package org.oppobridge.diagnostic;

import android.content.SharedPreferences;
import android.util.Log;

import io.github.libxposed.api.XposedInterface;

import java.util.Collections;
import java.util.Set;

/**
 * Reads the module's guard switches inside hooked processes.
 *
 * The values live in the framework-owned remote preferences group of the same name, mirrored
 * there by {@link TideRemoteConfig} in the companion app through libxposed Service. This is the
 * modern-API equivalent of the legacy XSharedPreferences file read: values stay available here
 * even when the Tidecross app process is not running, and changes are pushed by the framework.
 *
 * Only keys actually present in the group are returned; anything else is null so callers fall
 * back to the existing ContentProvider path. Read-only: hooked processes never write.
 */
final class TideModulePrefs {
    private static final String PREFS_NAME = BridgeProvider.PREFS;

    private static volatile XposedInterface framework;
    private static volatile SharedPreferences remotePrefs;
    private static boolean readyLogged;
    private static boolean frameworkMissingLogged;
    private static final Set<String> MISSING_LOGGED =
            Collections.synchronizedSet(new java.util.HashSet<String>());

    private TideModulePrefs() {
    }

    /** The XposedModule instance of the hooked process; gives access to libxposed remote prefs. */
    static void setFramework(XposedInterface fw) {
        if (fw != null) framework = fw;
    }

    private static void logOnce(String message) {
        try {
            WatchDiagnosticModule.guardLog(Log.INFO, "[prefs] " + message, null);
        } catch (Throwable ignored) {
            try {
                Log.i("TidePrefs", message);
            } catch (Throwable ignoredAgain) {
            }
        }
    }

    private static SharedPreferences obtain() {
        SharedPreferences cached = remotePrefs;
        if (cached != null) return cached;
        XposedInterface fw = framework;
        if (fw == null) {
            if (!frameworkMissingLogged) {
                frameworkMissingLogged = true;
                logOnce("framework unavailable");
            }
            return null;
        }
        try {
            SharedPreferences prefs = fw.getRemotePreferences(PREFS_NAME);
            if (prefs != null) {
                remotePrefs = prefs;
                if (!readyLogged) {
                    readyLogged = true;
                    logOnce("remote preferences ready (" + prefs.getClass().getName() + ")");
                }
                return prefs;
            }
        } catch (Throwable error) {
            if (!readyLogged) {
                readyLogged = true;
                logOnce("remote preferences failed: " + error.getClass().getSimpleName()
                        + ": " + error.getMessage());
            }
        }
        return null;
    }

    /** Returns null when the key is missing or unreadable, so the caller can use the provider. */
    static Boolean readBoolean(String key) {
        SharedPreferences p = obtain();
        if (p == null) return null;
        try {
            if (!p.contains(key)) {
                if (MISSING_LOGGED.add(key)) logOnce("remote missing key=" + key);
                return null;
            }
            return p.getBoolean(key, false);
        } catch (Throwable error) {
            return null;
        }
    }

    /** Returns null when the key is missing or unreadable, so the caller can use the provider. */
    static Set<String> readStringSet(String key) {
        SharedPreferences p = obtain();
        if (p == null) return null;
        try {
            if (!p.contains(key)) return null;
            Set<String> value = p.getStringSet(key, Collections.<String>emptySet());
            return value == null ? null : new java.util.HashSet<String>(value);
        } catch (Throwable error) {
            return null;
        }
    }
}
