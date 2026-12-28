package org.oppobridge.diagnostic;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Runs inside the OPPO Linker process. Reads OPPO's own iPhone link state and, after a real
 * disconnect, asks OPPO Linker itself to reconnect the saved iPhone (its own
 * IPhoneConnectionManager.connectByDeviceId entry), with a bounded exponential backoff.
 *
 * Read-only signals:
 *   - IPhoneConnectionManager.latestHfpState: OPPO's HFP connection state for a saved iPhone;
 *   - IPhoneConnectionProvider.agentConnectedFlag: whether the iPhone agent channel is up.
 * The reconnect action only calls OPPO's own connector for an already-bound iPhone; it never
 * creates a new pairing, never toggles Bluetooth and never reports device names or addresses.
 */
final class TideIphoneLinkProbe {
    private static final long INTERVAL_MS = 2000L;
    private static final long REFRESH_REPORT_MS = 10000L;
    private static final String MANAGER =
            "com.oplus.linker.feature.ios.client.connection.manager.IPhoneConnectionManager";
    private static final String PROVIDER =
            "com.oplus.linker.feature.ios.client.connection.core.IPhoneConnectionProvider";
    private static final String PREF_AUTO = "iphone_auto_reconnect";
    private static final AtomicBoolean STARTED = new AtomicBoolean(false);

    private TideIphoneLinkProbe() {
    }

    static void start(final ClassLoader cl) {
        if (cl == null) return;
        if (!STARTED.compareAndSet(false, true)) return;
        Thread probe = new Thread(() -> loop(cl), "Tide-IphoneLinkProbe");
        probe.setDaemon(true);
        probe.start();
    }

    private static void loop(ClassLoader cl) {
        boolean warned = false;
        Field hfpField = null;
        Field agentField = null;
        Object manager = null;
        Method connectByDeviceId = null;
        boolean everConnected = false;
        String state = "";
        int attempts = 0;
        long attemptStartedAt = 0L;
        long nextRetryAt = 0L;
        long lastReportAt = 0L;
        String deviceId = null;
        while (true) {
            try {
                if (hfpField == null) {
                    Class<?> provider = Class.forName(PROVIDER, false, cl);
                    agentField = provider.getDeclaredField("agentConnectedFlag");
                    agentField.setAccessible(true);
                    Class<?> managerClass = Class.forName(MANAGER, false, cl);
                    hfpField = managerClass.getDeclaredField("latestHfpState");
                    hfpField.setAccessible(true);
                    Object companion = managerClass.getField("Companion").get(null);
                    manager = companion.getClass().getMethod("getInstance").invoke(companion);
                    connectByDeviceId = managerClass.getMethod("connectByDeviceId", Context.class, String.class);
                }
                long now = SystemClock.elapsedRealtime();
                long wall = System.currentTimeMillis();
                boolean agentOn = agentField.getBoolean(null);
                Boolean hfp = (Boolean) hfpField.get(manager);
                boolean connected = Boolean.TRUE.equals(hfp) || agentOn;

                if (connected) {
                    everConnected = true;
                    if (!TideGuardMonitor.STATE_CONNECTED.equals(state) || attempts != 0) {
                        if (report(state = TideGuardMonitor.STATE_CONNECTED, 0)) lastReportAt = wall;
                    } else if (wall - lastReportAt >= REFRESH_REPORT_MS) {
                        if (report(state, 0)) lastReportAt = wall;
                    }
                    attempts = 0;
                    attemptStartedAt = 0L;
                    nextRetryAt = 0L;
                } else if (!everConnected) {
                    // Never observed a live connection since this process started: only reflect
                    // OPPO's explicit "not connected" answer, never initiate a connect here.
                    if (Boolean.FALSE.equals(hfp) && !TideGuardMonitor.STATE_DISCONNECTED.equals(state)) {
                        if (report(state = TideGuardMonitor.STATE_DISCONNECTED, 0)) lastReportAt = wall;
                    }
                } else {
                    boolean auto = autoReconnect();
                    if (!auto) {
                        attempts = 0;
                        attemptStartedAt = 0L;
                        nextRetryAt = 0L;
                        if (!TideGuardMonitor.STATE_DISCONNECTED.equals(state)) {
                            if (report(state = TideGuardMonitor.STATE_DISCONNECTED, 0)) lastReportAt = wall;
                        } else if (wall - lastReportAt >= REFRESH_REPORT_MS) {
                            if (report(state, 0)) lastReportAt = wall;
                        }
                    } else if (TideGuardMonitor.STATE_CONNECTING.equals(state) && attemptStartedAt > 0L
                            && now - attemptStartedAt > TideGuardMonitor.IPHONE_ATTEMPT_TIMEOUT_MS) {
                        // Our own reconnect request did not bring the link back within the timeout.
                        attemptStartedAt = 0L;
                        nextRetryAt = now + TideGuardMonitor.iphoneBackoffMs(attempts);
                    }

                    if (auto && attempts < TideGuardMonitor.IPHONE_MAX_ATTEMPTS) {
                        if (nextRetryAt == 0L && attemptStartedAt == 0L) {
                            // First wait after the disconnect, then try OPPO's own connector.
                            nextRetryAt = now + TideGuardMonitor.iphoneBackoffMs(0);
                            if (!TideGuardMonitor.STATE_CONNECTING.equals(state)) {
                                if (report(state = TideGuardMonitor.STATE_CONNECTING, attempts)) lastReportAt = wall;
                            }
                        } else if (attemptStartedAt == 0L && now >= nextRetryAt) {
                            Context context = WatchDiagnosticModule.appContext();
                            if (deviceId == null || deviceId.isEmpty()) deviceId = resolveDeviceId(manager);
                            if (context != null && deviceId != null && !deviceId.isEmpty()) {
                                connectByDeviceId.invoke(manager, context, deviceId);
                                attempts++;
                                attemptStartedAt = now;
                                nextRetryAt = 0L;
                                if (report(state = TideGuardMonitor.STATE_CONNECTING, attempts)) lastReportAt = wall;
                                WatchDiagnosticModule.guardLog(Log.INFO,
                                        "[iphone] reconnect requested via OPPO Linker attempt=" + attempts, null);
                            } else {
                                // No bound device information yet: back off and retry the lookup.
                                nextRetryAt = now + TideGuardMonitor.iphoneBackoffMs(Math.max(1, attempts));
                            }
                        } else if (TideGuardMonitor.STATE_CONNECTING.equals(state)
                                && wall - lastReportAt >= REFRESH_REPORT_MS) {
                            if (report(state, attempts)) lastReportAt = wall;
                        }
                    } else if (attemptStartedAt == 0L) {
                        // Retry budget exhausted (or auto turned off) and still disconnected.
                        if (!TideGuardMonitor.STATE_DISCONNECTED.equals(state)) {
                            if (report(state = TideGuardMonitor.STATE_DISCONNECTED, attempts)) lastReportAt = wall;
                        } else if (wall - lastReportAt >= REFRESH_REPORT_MS) {
                            if (report(state, attempts)) lastReportAt = wall;
                        }
                    }
                }
                warned = false;
            } catch (Throwable error) {
                if (!warned) {
                    warned = true;
                    WatchDiagnosticModule.guardLog(Log.WARN, "[iphone] link guard unavailable", error);
                }
            }
            try {
                Thread.sleep(INTERVAL_MS);
            } catch (InterruptedException stopped) {
                return;
            }
        }
    }

    private static boolean autoReconnect() {
        Boolean direct = TideModulePrefs.readBoolean(PREF_AUTO);
        if (direct != null) return direct;
        try {
            Context context = WatchDiagnosticModule.appContext();
            if (context != null) {
                Bundle reply = context.getContentResolver().call(
                        Uri.parse("content://" + WatchGuard.AUTHORITY), "get_config", null, null);
                if (reply != null && reply.containsKey(PREF_AUTO)) {
                    return reply.getBoolean(PREF_AUTO, true);
                }
            }
        } catch (Throwable ignored) {
        }
        return true;
    }

    /** Reads the saved iPhone device id from OPPO Linker's own bound-device answer. */
    private static String resolveDeviceId(Object manager) {
        try {
            Method getBound = manager.getClass().getMethod("getBoundIPhone");
            Object bound = getBound.invoke(manager);
            if (!(bound instanceof Bundle)) return null;
            String json = ((Bundle) bound).getString("key_data");
            if (json == null || json.isEmpty()) return null;
            JSONObject root = new JSONObject(json);
            JSONArray list = root.optJSONArray("deviceList");
            if (list == null) return null;
            String fallback = null;
            for (int i = 0; i < list.length(); i++) {
                JSONObject item = list.optJSONObject(i);
                if (item == null) continue;
                String id = item.optString("deviceId", "");
                if (id.isEmpty()) continue;
                if (item.optBoolean("isActive", false)) return id;
                if (fallback == null) fallback = id;
            }
            return fallback;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean report(String state, int attempts) {
        Context context = WatchDiagnosticModule.appContext();
        if (context == null) return false;
        try {
            Bundle data = new Bundle();
            data.putString("state", state);
            data.putLong("time", System.currentTimeMillis());
            data.putInt("attempts", attempts);
            data.putString("source", "linker");
            context.getContentResolver().call(
                    Uri.parse("content://" + WatchGuard.AUTHORITY), "report_iphone_link", null, data);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
