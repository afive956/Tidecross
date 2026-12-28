package org.oppobridge.diagnostic;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Lightweight liveness beacon sent from a hooked vendor process (OPPO Linker / InCallUI) to the
 * companion ContentProvider every 15 seconds. Only package name, role, pid and a timestamp are
 * reported; no user data is collected. OPPO Health reuses its existing 5-second state report as
 * its heartbeat instead of running this beacon.
 */
final class TideGuardBeacon {
    private static final long INTERVAL_MS = 15000L;
    private static final AtomicBoolean STARTED = new AtomicBoolean(false);
    private static volatile String packageName = "";
    private static volatile String role = "";

    private TideGuardBeacon() {
    }

    static void start(String pkg, String roleName) {
        if (pkg == null || pkg.isEmpty()) return;
        packageName = pkg;
        role = roleName == null ? "" : roleName;
        if (!STARTED.compareAndSet(false, true)) return;
        Thread beacon = new Thread(TideGuardBeacon::loop, "Tide-GuardBeacon");
        beacon.setDaemon(true);
        beacon.start();
    }

    private static void loop() {
        while (true) {
            try {
                send();
            } catch (Throwable ignored) {
            }
            try {
                Thread.sleep(INTERVAL_MS);
            } catch (InterruptedException stopped) {
                return;
            }
        }
    }

    private static void send() {
        Context context = WatchDiagnosticModule.appContext();
        if (context == null) return;
        TideGuardHeartbeat.write(context, packageName);
        Bundle data = new Bundle();
        data.putString("package", packageName);
        data.putString("role", role);
        data.putLong("time", System.currentTimeMillis());
        data.putInt("pid", Process.myPid());
        context.getContentResolver().call(
                Uri.parse("content://" + WatchGuard.AUTHORITY), "report_process_alive", null, data);
    }
}
