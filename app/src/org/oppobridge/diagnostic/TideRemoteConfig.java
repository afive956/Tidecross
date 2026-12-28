package org.oppobridge.diagnostic;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Log;

import java.util.HashSet;
import java.util.Set;

import io.github.libxposed.service.XposedService;
import io.github.libxposed.service.XposedServiceHelper;

/**
 * Mirrors the guard configuration into the LSPosed remote-preferences store.
 *
 * Modern libxposed modules cannot load the legacy XSharedPreferences class, and reading this
 * app's own shared_prefs file from a hooked process is blocked when the app process is dead.
 * The libxposed service API gives both sides a shared, framework-owned preference group that
 * survives the app process being stopped, so the hooks can read the switches directly.
 *
 * Only the six guard switches are mirrored; events, counters and diagnostics stay in the
 * app-private file. Missing local keys are written with the same defaults as the provider's
 * get_config reply so hooked processes never need to fall back to the provider.
 */
final class TideRemoteConfig {
    private static final String TAG = "TideRemoteConfig";
    private static final String GROUP = BridgeProvider.PREFS;

    private static final String[] BOOLEAN_DEFAULTS = {
            "auto_reconnect", "true",
            "iphone_auto_reconnect", "true",
            "notification_unlock", "false",
            "call_guard_enabled", "false",
            "inbound_allowlist_only", "false",
    };

    private static final Object LOCK = new Object();
    private static Context appContext;
    private static volatile XposedService service;
    private static boolean started;
    private static SharedPreferences.OnSharedPreferenceChangeListener localListener;

    private TideRemoteConfig() {
    }

    static void start(Context context) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        if (app == null) app = context;
        synchronized (LOCK) {
            if (started) return;
            started = true;
            appContext = app;
            try {
                XposedServiceHelper.registerListener(new XposedServiceHelper.OnServiceListener() {
                    @Override
                    public void onServiceBind(XposedService bound) {
                        service = bound;
                        Log.i(TAG, "xposed service bound");
                        sync();
                    }

                    @Override
                    public void onServiceDied(XposedService dead) {
                        if (service == dead) service = null;
                    }
                });
            } catch (Throwable error) {
                Log.w(TAG, "service listener registration failed: " + error);
            }
            try {
                SharedPreferences prefs = app.getSharedPreferences(GROUP, Context.MODE_PRIVATE);
                localListener = new SharedPreferences.OnSharedPreferenceChangeListener() {
                    @Override
                    public void onSharedPreferenceChanged(SharedPreferences p, String key) {
                        if (isConfigKey(key)) sync();
                    }
                };
                prefs.registerOnSharedPreferenceChangeListener(localListener);
            } catch (Throwable error) {
                Log.w(TAG, "local listener registration failed: " + error);
            }
        }
        sync();
    }

    private static boolean isConfigKey(String key) {
        if (key == null) return false;
        if ("inbound_allow".equals(key)) return true;
        for (int i = 0; i < BOOLEAN_DEFAULTS.length; i += 2) {
            if (BOOLEAN_DEFAULTS[i].equals(key)) return true;
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    static void sync() {
        XposedService current = service;
        Context app = appContext;
        if (current == null || app == null) return;
        synchronized (LOCK) {
            try {
                SharedPreferences local = app.getSharedPreferences(GROUP, Context.MODE_PRIVATE);
                SharedPreferences remote = current.getRemotePreferences(GROUP);
                SharedPreferences.Editor editor = remote.edit();
                for (int i = 0; i < BOOLEAN_DEFAULTS.length; i += 2) {
                    String key = BOOLEAN_DEFAULTS[i];
                    boolean fallback = "true".equals(BOOLEAN_DEFAULTS[i + 1]);
                    editor.putBoolean(key, local.getBoolean(key, fallback));
                }
                Set<String> allow = null;
                try {
                    allow = local.getStringSet("inbound_allow", null);
                } catch (Throwable ignored) {
                }
                editor.putStringSet("inbound_allow",
                        allow == null ? new HashSet<String>() : new HashSet<String>(allow));
                if (!editor.commit()) Log.w(TAG, "remote config commit returned false");
            } catch (Throwable error) {
                Log.w(TAG, "remote config sync failed: " + error);
            }
        }
    }
}
