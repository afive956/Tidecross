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
 * IPhoneConnectionManager.connectByDeviceId entry), with capped exponential backoff that keeps
 * retrying until the link returns or the user turns the feature off.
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
    private static final long CONFIG_RETRY_MS = 30000L;
    private static final String MANAGER =
            "com.oplus.linker.feature.ios.client.connection.manager.IPhoneConnectionManager";
    private static final String PROVIDER =
            "com.oplus.linker.feature.ios.client.connection.core.IPhoneConnectionProvider";
    private static final String PREF_AUTO = "iphone_auto_reconnect";
    private static final AtomicBoolean STARTED = new AtomicBoolean(false);
    private static final AtomicBoolean CONFIG_FETCHING = new AtomicBoolean(false);
    private static volatile Boolean cachedAuto;
    private static volatile long cachedAutoAt;
    private static volatile long lastConfigAttemptAt;

    private TideIphoneLinkProbe() {
    }

    static void start(final ClassLoader cl) {
        if (cl == null) return;
        if (!STARTED.compareAndSet(false, true)) return;
        Thread probe = new Thread(() -> loop(cl), "Tide-IphoneLinkProbe");
        probe.setDaemon(true);
        probe.start();
        TideIphoneReportQueue.start();
    }

    private static void loop(ClassLoader cl) {
        boolean warned = false;
        Field hfpField = null;
        Field agentField = null;
        Object manager = null;
        Method connectByDeviceId = null;
        boolean knownDevice = false;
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
                    knownDevice = true;
                    if (!TideGuardMonitor.STATE_CONNECTED.equals(state) || attempts != 0) {
                        boolean wasDisconnected = !TideGuardMonitor.STATE_CONNECTED.equals(state);
                        if (report(state = TideGuardMonitor.STATE_CONNECTED, 0)) lastReportAt = wall;
                        if (wasDisconnected) log("[iphone] link connected", null);
                    } else if (wall - lastReportAt >= REFRESH_REPORT_MS) {
                        if (report(state, 0)) lastReportAt = wall;
                    }
                    attempts = 0;
                    attemptStartedAt = 0L;
                    nextRetryAt = 0L;
                } else {
                    // A Linker process restart must not forget that this phone has a bound iPhone.
                    // OPPO's own bound-device answer is enough evidence to keep trying after a
                    // restart; the old implementation required observing a live connection in this
                    // very process, which made a restart while disconnected permanently stale.
                    if (!knownDevice) {
                        if (deviceId == null || deviceId.isEmpty()) deviceId = resolveDeviceId(manager);
                        if (deviceId != null && !deviceId.isEmpty()) {
                            knownDevice = true;
                            log("[iphone] bound device found; reconnect guard armed", null);
                        }
                    }
                    boolean auto = autoReconnect();
                    if (!TideGuardMonitor.shouldRetryIphone(auto, knownDevice)) {
                        attempts = 0;
                        attemptStartedAt = 0L;
                        nextRetryAt = 0L;
                        if (!TideGuardMonitor.STATE_DISCONNECTED.equals(state)) {
                            if (report(state = TideGuardMonitor.STATE_DISCONNECTED, 0)) {
                                lastReportAt = wall;
                            }
                            log(!auto ? "[iphone] auto reconnect is off"
                                    : "[iphone] link disconnected; no bound iPhone reported", null);
                        } else if (wall - lastReportAt >= REFRESH_REPORT_MS) {
                            if (report(state, 0)) lastReportAt = wall;
                        }
                    } else {
                        if (TideGuardMonitor.STATE_CONNECTING.equals(state) && attemptStartedAt > 0L
                                && now - attemptStartedAt > TideGuardMonitor.IPHONE_ATTEMPT_TIMEOUT_MS) {
                            // Our own reconnect request did not bring the link back within the
                            // timeout. Keep retrying with the capped backoff; do not give up.
                            attemptStartedAt = 0L;
                            nextRetryAt = now + TideGuardMonitor.iphoneBackoffMs(attempts);
                            log("[iphone] reconnect attempt timed out after " + attempts, null);
                        }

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
                                try {
                                    connectByDeviceId.invoke(manager, context, deviceId);
                                    attempts++;
                                    attemptStartedAt = now;
                                    nextRetryAt = 0L;
                                    if (report(state = TideGuardMonitor.STATE_CONNECTING, attempts)) {
                                        lastReportAt = wall;
                                    }
                                    log("[iphone] reconnect requested via OPPO Linker attempt="
                                            + attempts, null);
                                } catch (Throwable callError) {
                                    attempts++;
                                    attemptStartedAt = 0L;
                                    nextRetryAt = now + TideGuardMonitor.iphoneBackoffMs(attempts);
                                    if (report(state = TideGuardMonitor.STATE_CONNECTING, attempts)) {
                                        lastReportAt = wall;
                                    }
                                    log("[iphone] reconnect invoke failed attempt=" + attempts,
                                            callError);
                                }
                            } else {
                                // No bound device information yet: back off and retry the lookup.
                                nextRetryAt = now + TideGuardMonitor.iphoneBackoffMs(Math.max(1, attempts));
                                log("[iphone] reconnect deferred; context or bound device missing", null);
                            }
                        } else if (TideGuardMonitor.STATE_CONNECTING.equals(state)
                                && wall - lastReportAt >= REFRESH_REPORT_MS) {
                            if (report(state, attempts)) lastReportAt = wall;
                        }
                    }
                }
                warned = false;
            } catch (Throwable error) {
                if (!warned) {
                    warned = true;
                    log("[iphone] link guard unavailable", error);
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
        if (direct != null) {
            cachedAuto = direct;
            cachedAutoAt = System.currentTimeMillis();
            return direct;
        }
        long now = System.currentTimeMillis();
        if ((cachedAuto == null || now - cachedAutoAt > CONFIG_RETRY_MS)
                && now - lastConfigAttemptAt > CONFIG_RETRY_MS) {
            if (CONFIG_FETCHING.compareAndSet(false, true)) {
                lastConfigAttemptAt = now;
                Thread config = new Thread(() -> {
                    try {
                        Context context = WatchDiagnosticModule.appContext();
                        if (context != null) {
                            Bundle reply = context.getContentResolver().call(
                                    Uri.parse("content://" + WatchGuard.AUTHORITY),
                                    "get_config", null, null);
                            if (reply != null && reply.containsKey(PREF_AUTO)) {
                                cachedAuto = reply.getBoolean(PREF_AUTO, true);
                                cachedAutoAt = System.currentTimeMillis();
                            }
                        }
                    } catch (Throwable ignored) {
                    } finally {
                        CONFIG_FETCHING.set(false);
                    }
                }, "Tide-IphoneConfig");
                config.setDaemon(true);
                config.start();
            }
        }
        // Never wait for Tidecross in the reconnect loop. The shared preference is authoritative
        // when available; the provider fallback is applied on a separate daemon thread.
        return cachedAuto != null ? cachedAuto : true;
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
        return TideIphoneReportQueue.enqueue(state, System.currentTimeMillis(), attempts, "linker");
    }

    /** Logs through both logcat and the LSPosed module log; independent of the Tidecross app. */
    private static void log(String message, Throwable error) {
        try {
            if (error == null) Log.i("TideIphone", message);
            else Log.w("TideIphone", message, error);
        } catch (Throwable ignored) {
        }
        WatchDiagnosticModule.guardLog(error == null ? Log.INFO : Log.WARN, message, error);
    }
}
