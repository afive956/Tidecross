package org.oppobridge.diagnostic;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Reads the iPhone link state that OPPO Linker keeps for its own iPhone connection and forwards
 * it to the companion provider. Two read-only signals are combined:
 *   - IPhoneConnectionManager.latestHfpState: OPPO's own HFP connection state for a saved iPhone
 *     (set by its HFP-state handler after matching the device against the saved iPhone table);
 *   - IPhoneConnectionProvider.agentConnectedFlag: whether the iPhone agent channel is up.
 * Nothing is connected, disconnected or toggled, and no device address or name is reported.
 */
final class TideIphoneLinkProbe {
    private static final String TAG = "OPPOWatchBridge";
    private static final long INTERVAL_MS = 5000L;
    private static final String MANAGER =
            "com.oplus.linker.feature.ios.client.connection.manager.IPhoneConnectionManager";
    private static final String PROVIDER =
            "com.oplus.linker.feature.ios.client.connection.core.IPhoneConnectionProvider";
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
                }
                boolean agentOn = agentField.getBoolean(null);
                Boolean hfpState = (Boolean) hfpField.get(manager);
                Boolean connected;
                if (Boolean.TRUE.equals(hfpState) || agentOn) {
                    connected = Boolean.TRUE;
                } else if (Boolean.FALSE.equals(hfpState)) {
                    connected = Boolean.FALSE;
                } else {
                    connected = null; // no explicit signal yet; keep the previous state
                }
                if (connected != null) {
                    report(connected);
                    warned = false;
                }
            } catch (Throwable error) {
                if (!warned) {
                    warned = true;
                    WatchDiagnosticModule.guardLog(Log.WARN, "[iphone] link probe unavailable", error);
                }
            }
            try {
                Thread.sleep(INTERVAL_MS);
            } catch (InterruptedException stopped) {
                return;
            }
        }
    }

    private static void report(boolean connected) {
        Context context = WatchDiagnosticModule.appContext();
        if (context == null) return;
        Bundle data = new Bundle();
        data.putString("state", connected
                ? TideGuardMonitor.STATE_CONNECTED : TideGuardMonitor.STATE_DISCONNECTED);
        data.putLong("time", System.currentTimeMillis());
        data.putString("source", "linker");
        context.getContentResolver().call(
                Uri.parse("content://" + WatchGuard.AUTHORITY), "report_iphone_link", null, data);
    }
}
