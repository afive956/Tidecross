package org.oppobridge.diagnostic;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * OPPO-specific connection guard prototype. Runs only inside com.heytap.health:transport.
 *
 * It observes OPPO's own Apple Watch iWatch connector and, after a real disconnect, asks that
 * SAME native connector to reconnect with its original Node/R1/key. It never forks a new BLE
 * stack, never toggles Bluetooth and never stops/reboots OPPO Health. Retries are bounded and
 * exponentially spaced. All state is reported to the companion ContentProvider for display.
 */
final class WatchGuard {
    static final String TAG = "OPPOWatchBridge";
    static final String AUTHORITY = "org.oppobridge.watchbridge.bridge";
    static final int MAX_ATTEMPTS = 8;
    /** Changes whenever OPPO Health starts a fresh hook process; its retry counter starts at 0. */
    static final String RUN_ID = UUID.randomUUID().toString();

    private static final Object LOCK = new Object();
    private static volatile Context hostContext;
    private static volatile ScheduledExecutorService worker;
    private static volatile Object appleNode;
    private static volatile String appleNodeId;
    private static volatile String state = "UNKNOWN";
    private static volatile String reason = "not_started";
    private static volatile long stateChangedAt = System.currentTimeMillis();
    private static volatile long lastConnectedAt = 0L;
    private static volatile long lastRequestElapsed = 0L;
    private static volatile long nextAttemptElapsed = 0L;
    private static volatile int attempts = 0;
    private static volatile long retryDispatched = 0L;
    private static volatile boolean dispatchingRetry = false;
    private static volatile boolean autoReconnect = true;
    private static volatile long configReadAt = 0L;
    private static volatile boolean configReadOk = false;
    private static volatile boolean publishDirty = true;
    private static volatile long lastPublishElapsed = 0L;
    private static volatile long lastPublishErrorElapsed = 0L;
    private static volatile boolean started = false;
    private static volatile boolean configRequested = false;
    private static volatile boolean configLogged = false;

    private WatchGuard() {
    }

    static void start(Context ignored) {
        synchronized (LOCK) {
            if (started) return;
            started = true;
            worker = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "OB-WatchGuard");
                t.setDaemon(true);
                return t;
            });
            worker.scheduleWithFixedDelay(WatchGuard::tick, 1, 1, TimeUnit.SECONDS);
            logI("[guard] controller scheduled");
        }
    }

    private static void tick() {
        try {
            ensureContext();
            if (hostContext != null) TideGuardHeartbeat.write(hostContext, "com.heytap.health");
            long now = SystemClock.elapsedRealtime();
            if (!configReadOk || now - configReadAt > 5000L) readConfig();
            String current = state;
            if ("CONNECTING".equals(current) && lastRequestElapsed > 0L
                    && now - lastRequestElapsed > 46500L) {
                logW("[guard] native request waited more than 46.5s -> treat as timeout", null);
                onDisconnected("request_timeout", true);
            }
            if ("DISCONNECTED".equals(state) && autoReconnect && appleNode != null
                    && attempts < MAX_ATTEMPTS && nextAttemptElapsed > 0L && now >= nextAttemptElapsed) {
                dispatchRetry();
            }
            if (publishDirty || now - lastPublishElapsed > 5000L) publish();
        } catch (Throwable error) {
            logW("[guard] tick failed safely", error);
        }
    }

    private static void ensureContext() {
        if (hostContext != null) return;
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            if (app instanceof Context) hostContext = (Context) app;
        } catch (Throwable ignored) {
        }
    }

    private static void readConfig() {
        configReadAt = SystemClock.elapsedRealtime();
        Boolean direct = TideModulePrefs.readBoolean("auto_reconnect");
        if (direct != null) {
            boolean changed = autoReconnect != direct;
            autoReconnect = direct;
            configReadOk = true;
            if (!configLogged || changed) {
                configLogged = true;
                logI("[guard] remote auto_reconnect=" + direct + (changed ? " (changed)" : ""));
            }
            return;
        }
        if (hostContext == null) return;
        try {
            Bundle result = hostContext.getContentResolver().call(
                    Uri.parse("content://" + AUTHORITY), "get_config", null, null);
            if (result != null && result.containsKey("auto_reconnect")) {
                boolean providerValue = result.getBoolean("auto_reconnect", true);
                boolean providerChanged = autoReconnect != providerValue;
                autoReconnect = providerValue;
                configReadOk = true;
                if (!configLogged || providerChanged) {
                    configLogged = true;
                    logI("[guard] provider auto_reconnect=" + providerValue
                            + (providerChanged ? " (changed)" : ""));
                }
            }
        } catch (Throwable error) {
            // Keep the safe prototype default if the companion provider is temporarily busy.
            if (!configRequested) logW("[guard] config provider not ready: " + error, null);
            if (!configRequested) configRequested = true;
        }
    }

    private static void publish() {
        Context ctx = hostContext;
        if (ctx == null) return;
        try {
            Bundle data = new Bundle();
            data.putString("state", state);
            data.putString("reason", reason);
            data.putLong("state_changed_at", stateChangedAt);
            data.putLong("last_connected_at", lastConnectedAt);
            data.putLong("updated_at", System.currentTimeMillis());
            data.putInt("pid", android.os.Process.myPid());
            data.putInt("attempts", attempts);
            data.putLong("retry_dispatched", retryDispatched);
            data.putString("retry_run_id", RUN_ID);
            data.putBoolean("auto_reconnect", autoReconnect);
            ctx.getContentResolver().call(Uri.parse("content://" + AUTHORITY), "report_state", null, data);
            publishDirty = false;
        } catch (Throwable error) {
            long now = SystemClock.elapsedRealtime();
            if (lastPublishErrorElapsed == 0L || now - lastPublishErrorElapsed > 300000L) {
                lastPublishErrorElapsed = now;
                logW("[guard] state provider unavailable: " + error, null);
            }
        }
        lastPublishElapsed = SystemClock.elapsedRealtime();
    }

    private static void markDirty() {
        publishDirty = true;
    }

    /** Entry point called by the read/write interceptor after the original method has returned. */
    static void observe(String owner, String method, Object[] args, Object result, Throwable failure) {
        try {
            if ("com.heytap.health.oaf.impl.i".equals(owner)) {
                if ("f".equals(method) && args.length >= 3 && args[0] != null) {
                    onConnectRequest(args[0], Boolean.TRUE.equals(args[1]), String.valueOf(args[2]));
                } else if ("g".equals(method) && Boolean.TRUE.equals(result)) {
                    // g(true) can be used by both success and failure code paths, so it is
                    // intentionally NOT used as a success trigger for the guard state machine.
                    logI("[guard] i.g returned true (informational only)");
                }
                return;
            }
            if ("com.heytap.health.linkage.watch.m".equals(owner)) {
                if ("onPeerConnected".equals(method) && args.length >= 1) onPeerConnected(args[0]);
                else if ("onPeerDisconnected".equals(method) && args.length >= 1) onPeerDisconnected(args[0]);
                return;
            }
            if ("com.heytap.health.oaf.impl.h".equals(owner)) {
                if ("onConnectionInitiated".equals(method)) {
                    onConnectionInitiated();
                } else if ("onConnectionSuccess".equals(method)) {
                    onConnected("panta_connection_success");
                } else if ("onConnectionFailure".equals(method)) {
                    Object err = args.length >= 2 ? args[1] : failure;
                    onConnectionFailure(err instanceof Throwable ? (Throwable) err : failure);
                }
                return;
            }
        } catch (Throwable error) {
            logW("[guard] observe failed safely", error);
        }
    }

    // ---- callbacks from WatchDiagnosticModule (all called after chain.proceed) ----

    static void onConnectRequest(Object node, boolean retry, String why) {
        if (node == null) return;
        long now = SystemClock.elapsedRealtime();
        synchronized (LOCK) {
            appleNode = node;
            appleNodeId = nodeId(node);
            if (!dispatchingRetry) attempts = 0;
            state = "CONNECTING";
            reason = shorten(why, 100);
            stateChangedAt = System.currentTimeMillis();
            lastRequestElapsed = now;
            nextAttemptElapsed = 0L;
            markDirty();
        }
        logI("[guard] native connect request accepted, retry=" + retry
                + (dispatchingRetry ? " source=bridge_guard" : " source=oppo_health"));
    }

    static void onConnectionInitiated() {
        synchronized (LOCK) {
            if (!"CONNECTED".equals(state)) {
                state = "CONNECTING";
                reason = "panta_connection_initiated";
                stateChangedAt = System.currentTimeMillis();
                markDirty();
            }
        }
    }

    static void onConnected(String why) {
        long now = SystemClock.elapsedRealtime();
        synchronized (LOCK) {
            state = "CONNECTED";
            reason = why;
            stateChangedAt = System.currentTimeMillis();
            lastConnectedAt = stateChangedAt;
            lastRequestElapsed = now;
            nextAttemptElapsed = 0L;
            attempts = 0;
            markDirty();
        }
        logI("[guard] CONNECTED via " + why + " (attempt budget reset)");
    }

    static void onConnectionFailure(Throwable error) {
        String detail = error == null ? "null" : (error.getClass().getSimpleName() + ":" + shorten(error.getMessage(), 140));
        boolean permanentPairError = detail.contains("bond reject") || detail.contains("bond timeout");
        logW("[guard] PantaConnect failure: " + detail, null);
        if (permanentPairError) {
            synchronized (LOCK) {
                state = "DISCONNECTED";
                reason = "pairing_rejected_no_retry";
                stateChangedAt = System.currentTimeMillis();
                nextAttemptElapsed = Long.MAX_VALUE;
                markDirty();
            }
        } else {
            onDisconnected("panta_failure:" + (error == null ? "unknown" : error.getClass().getSimpleName()), true);
        }
    }

    /** Called for an Apple Watch LinkService node that was registered by i.f(Node,...). */
    static void onPeerConnected(Object node) {
        String id = nodeId(node);
        if (!isTrackedAppleNode(id)) return;
        onConnected("link_service_peer_connected");
    }

    static void onPeerDisconnected(Object node) {
        String id = nodeId(node);
        if (!isTrackedAppleNode(id)) return;
        int code = nodeErrorCode(node);
        logI("[guard] Apple Watch peer disconnected, errorCode=" + code);
        onDisconnected("peer_disconnected:errorCode=" + code, true);
    }

    /** Apple-specific connector callbacks. No automatic retry is scheduled from these directly;
     *  LinkService's m.onPeerDisconnected / PantaConnect's onConnectionFailure are the guarded triggers. */
    static void onAccessoryState(boolean connected, String why) {
        if (connected) onConnected(why);
        else onDisconnected(why, false);
    }

    private static void onDisconnected(String why, boolean schedule) {
        long now = SystemClock.elapsedRealtime();
        boolean wasConnected;
        synchronized (LOCK) {
            wasConnected = "CONNECTED".equals(state);
            state = "DISCONNECTED";
            reason = why;
            stateChangedAt = System.currentTimeMillis();
            lastRequestElapsed = 0L;
            if (schedule) {
                if (wasConnected || attempts == 0) attempts = 0;
                long delay = attempts == 0 ? 5000L : backoffMs(attempts);
                nextAttemptElapsed = now + delay;
                logW("[guard] disconnected, next native retry in " + delay + "ms, attempts=" + attempts, null);
            }
            markDirty();
        }
    }

    private static long backoffMs(int completedAttempts) {
        // 15s, 30s, 60s, 120s, then 300s. Together with the 44s native timeout this is intentionally slow.
        switch (completedAttempts) {
            case 0: return 5000L;
            case 1: return 15000L;
            case 2: return 30000L;
            case 3: return 60000L;
            case 4: return 120000L;
            default: return 300000L;
        }
    }

    private static void dispatchRetry() {
        Object node;
        int nextAttempt;
        long now = SystemClock.elapsedRealtime();
        synchronized (LOCK) {
            if (!"DISCONNECTED".equals(state) || !autoReconnect || appleNode == null || attempts >= MAX_ATTEMPTS) return;
            node = appleNode;
            attempts++;
            nextAttempt = attempts;
            dispatchingRetry = true;
            retryDispatched++;
            state = "CONNECTING";
            reason = "guard_native_retry_" + nextAttempt;
            stateChangedAt = System.currentTimeMillis();
            lastRequestElapsed = now;
            nextAttemptElapsed = 0L;
            markDirty();
        }
        logI("[guard] dispatching native OPPO reconnect via oaf.impl.i.f, attempt=" + nextAttempt);
        try {
            ClassLoader cl = node.getClass().getClassLoader();
            Class<?> nodeClass = Class.forName("com.oplus.wearable.linkservice.sdk.Node", false, cl);
            Class<?> connector = Class.forName("com.heytap.health.oaf.impl.i", false, cl);
            Method f = connector.getDeclaredMethod("f", nodeClass, boolean.class, String.class);
            f.setAccessible(true);
            f.invoke(null, node, false, "OppoWatchBridge guard retry " + nextAttempt);
        } catch (Throwable error) {
            logW("[guard] native retry invocation failed", error);
            dispatchingRetry = false;
            onDisconnected("guard_invoke_failed:" + error.getClass().getSimpleName(), true);
            return;
        } finally {
            dispatchingRetry = false;
        }
        // If OPPO neither succeeds nor calls onConnectionFailure, the watchdog sees the 46.5s timeout.
    }

    private static boolean isTrackedAppleNode(String id) {
        if (id == null) return false;
        String tracked = appleNodeId;
        return tracked != null && tracked.equals(id);
    }

    private static String nodeId(Object node) {
        try {
            Method m = node.getClass().getMethod("getNodeId");
            Object v = m.invoke(node);
            return v == null ? null : String.valueOf(v);
        } catch (Throwable error) {
            return null;
        }
    }

    private static int nodeErrorCode(Object node) {
        try {
            Method m = node.getClass().getMethod("getErrorCode");
            Object v = m.invoke(node);
            return v instanceof Number ? ((Number) v).intValue() : Integer.MIN_VALUE;
        } catch (Throwable error) {
            return Integer.MIN_VALUE;
        }
    }

    private static String shorten(String value, int max) {
        if (value == null) return "null";
        String line = value.replace('\n', ' ').replace('\r', ' ');
        return line.length() <= max ? line : line.substring(0, max) + "…";
    }

    private static void logI(String message) {
        WatchDiagnosticModule.guardLog(Log.INFO, message, null);
    }

    private static void logW(String message, Throwable error) {
        WatchDiagnosticModule.guardLog(Log.WARN, message, error);
    }
}
