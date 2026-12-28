package org.oppobridge.diagnostic;

import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Set;

/**
 * Low-frequency liveness marker for the module threads running inside vendor processes.
 *
 * The root guard reads the file mtime from outside the Tidecross app. One small timestamp write
 * per minute is enough; a process that is dead or whose hook thread is blocked stops refreshing
 * it, which is exactly what the guard needs to know. The file contains no user data.
 */
final class TideGuardHeartbeat {
    private static final long WRITE_INTERVAL_MS = 60000L;
    private static final Object LOCK = new Object();
    private static final Set<String> LOGGED_PATHS = new HashSet<>();
    private static long lastWriteElapsed;
    private static long lastErrorElapsed;

    private TideGuardHeartbeat() {
    }

    static void write(Context context, String packageName) {
        if (context == null || packageName == null) return;
        String role;
        if ("com.oplus.linker".equals(packageName)) role = "linker";
        else if ("com.heytap.health".equals(packageName)) role = "health";
        else if ("com.android.incallui".equals(packageName)) role = "call";
        else return;
        long now = SystemClock.elapsedRealtime();
        synchronized (LOCK) {
            if (lastWriteElapsed > 0L && now - lastWriteElapsed < WRITE_INTERVAL_MS) return;
            lastWriteElapsed = now;
        }
        try {
            byte[] value = Long.toString(System.currentTimeMillis()).getBytes(StandardCharsets.UTF_8);
            File ce = context.getFilesDir();
            writeOne(ce, role, value);
            Context deContext = null;
            try {
                deContext = context.createDeviceProtectedStorageContext();
            } catch (Throwable ignored) {
            }
            File de = deContext == null ? null : deContext.getFilesDir();
            if (de != null && (ce == null || !de.equals(ce))) writeOne(de, role, value);
            File external = null;
            try {
                external = context.getExternalFilesDir(null);
            } catch (Throwable ignored) {
            }
            if (external != null && (ce == null || !external.equals(ce))) {
                writeOne(external, role, value);
            }
        } catch (Throwable error) {
            logFailure(role, null, error);
        }
    }

    private static void writeOne(File dir, String role, byte[] value) {
        if (dir == null) return;
        File marker = new File(dir, "tidecross_guard_" + role + ".heartbeat");
        try {
            try (FileOutputStream out = new FileOutputStream(marker, false)) {
                out.write(value);
            }
            synchronized (LOGGED_PATHS) {
                if (LOGGED_PATHS.add(marker.getAbsolutePath())) {
                    WatchDiagnosticModule.guardLog(Log.INFO,
                            "[heartbeat] wrote " + role + " file=" + marker.getAbsolutePath(), null);
                }
            }
        } catch (Throwable error) {
            logFailure(role, dir, error);
        }
    }

    private static void logFailure(String role, File dir, Throwable error) {
        long now = SystemClock.elapsedRealtime();
        if (lastErrorElapsed > 0L && now - lastErrorElapsed < 300000L) return;
        lastErrorElapsed = now;
        try {
            WatchDiagnosticModule.guardLog(Log.WARN,
                    "[heartbeat] write failed role=" + role
                            + " dir=" + (dir == null ? "null" : dir.getAbsolutePath()), error);
        } catch (Throwable ignored) {
        }
    }
}
