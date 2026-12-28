package org.oppobridge.diagnostic;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Optional root watchdog for the vendor-process hooks.
 *
 * It is deliberately a small shell loop, not a Java daemon: one pid check and one heartbeat mtime
 * check per service per minute, no wake lock, and no dumpsys unless a recovery action is needed.
 * The guard only restarts OPPO Health / OPPO Linker when the process is missing or when their
 * module heartbeat has gone stale. It never reboots, never changes Bluetooth and never clears data.
 */
final class TideRootGuard {
    static final String PREFS = "tidecross_ui_prefs";
    static final String KEY_ENABLED = "root_guard_enabled";
    static final String SCRIPT_NAME = "tidecross_root_guard.sh";

    private static final String PID_FILE = "/data/local/tmp/tidecross_root_guard.pid";
    private static final String LOG_FILE = "/data/local/tmp/tidecross_root_guard.log";
    private static final String LINKER = "com.oplus.linker";
    private static final String HEALTH = "com.heytap.health";
    private static final String[] SU_BINARIES = {
            "su", "/data/adb/ksu/bin/su", "/data/adb/magisk/su", "/system/bin/su"
    };

    private static final Object IO_LOCK = new Object();
    private static final Object CACHE_LOCK = new Object();
    private static volatile boolean checked;
    private static volatile boolean running;
    private static volatile boolean rootDenied;
    private static volatile boolean busy;
    private static volatile int pid;
    private static volatile long lastCheckAt;

    interface Callback {
        void done();
    }

    interface LogCallback {
        void done(String text);
    }

    private TideRootGuard() {
    }

    static boolean isEnabled(Context context) {
        return context != null && context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, false);
    }

    static boolean checked() {
        return checked;
    }

    static boolean running() {
        return running;
    }

    static boolean rootDenied() {
        return rootDenied;
    }

    static boolean busy() {
        return busy;
    }

    static int pid() {
        return pid;
    }

    static long lastCheckAt() {
        return lastCheckAt;
    }

    /** Enable and start the guard; the root prompt may wait for the user. */
    static void enableAsync(final Context context, final Callback callback) {
        final Context app = context.getApplicationContext();
        Thread worker = new Thread(() -> {
            busy = true;
            try {
                syncBlocking(app, true);
            } finally {
                busy = false;
            }
            if (callback != null) callback.done();
        }, "Tide-RootGuardEnable");
        worker.start();
    }

    /** Stop first, then turn the preference off only if root actually stopped it. */
    static void disableAsync(final Context context, final Callback callback) {
        final Context app = context.getApplicationContext();
        Thread worker = new Thread(() -> {
            busy = true;
            try {
                synchronized (IO_LOCK) {
                    SuResult stop = runSu(stopCommand(), 15);
                    if (stop.ok) {
                        app.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                                .putBoolean(KEY_ENABLED, false).apply();
                        synchronized (CACHE_LOCK) {
                            checked = true;
                            running = false;
                            rootDenied = false;
                            pid = 0;
                            lastCheckAt = System.currentTimeMillis();
                        }
                    } else {
                        synchronized (CACHE_LOCK) {
                            checked = true;
                            rootDenied = true;
                            lastCheckAt = System.currentTimeMillis();
                        }
                    }
                }
            } finally {
                busy = false;
            }
            if (callback != null) callback.done();
        }, "Tide-RootGuardStop");
        worker.start();
    }

    /** Start or refresh the guard. Safe to call on resume and from the boot receiver. */
    static void syncAsync(final Context context, final Callback callback) {
        final Context app = context.getApplicationContext();
        Thread worker = new Thread(() -> {
            busy = true;
            try {
                syncBlocking(app, false);
            } finally {
                busy = false;
            }
            if (callback != null) callback.done();
        }, "Tide-RootGuardSync");
        worker.start();
    }

    static void refreshAsync(Context context, Callback callback) {
        syncAsync(context, callback);
    }

    private static void syncBlocking(Context context, boolean enableRequested) {
        synchronized (IO_LOCK) {
            if (!enableRequested && !isEnabled(context)) {
                runSu(stopCommand(), 15);
                synchronized (CACHE_LOCK) {
                    checked = true;
                    running = false;
                    rootDenied = false;
                    pid = 0;
                    lastCheckAt = System.currentTimeMillis();
                }
                return;
            }
            boolean changed = writeScript(context);
            if (changed) runSu(stopCommand(), 15);
            SuResult result = runSu(startCommand(context), 45);
            int foundPid = parseRunning(result.output);
            boolean started = result.ok && foundPid > 0;
            if (enableRequested) {
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                        .putBoolean(KEY_ENABLED, started).apply();
            }
            synchronized (CACHE_LOCK) {
                checked = true;
                rootDenied = !result.ok;
                running = started;
                pid = foundPid;
                lastCheckAt = System.currentTimeMillis();
            }
        }
    }

    static void readLogAsync(Context context, final int lines, final LogCallback callback) {
        final Context app = context.getApplicationContext();
        Thread worker = new Thread(() -> {
            int count = Math.max(1, Math.min(200, lines));
            SuResult result = runSu("tail -n " + count + " " + LOG_FILE + " 2>/dev/null", 15);
            if (callback != null) callback.done(result.ok ? result.output : "");
        }, "Tide-RootGuardLog");
        worker.start();
    }

    private static boolean writeScript(Context context) {
        File dir = context.getFilesDir();
        if (dir == null) return false;
        File target = new File(dir, SCRIPT_NAME);
        byte[] wanted = buildScript().getBytes(StandardCharsets.UTF_8);
        try {
            if (target.isFile() && target.length() == wanted.length) {
                byte[] current = new byte[(int) target.length()];
                try (InputStream in = new java.io.FileInputStream(target)) {
                    int off = 0;
                    while (off < current.length) {
                        int read = in.read(current, off, current.length - off);
                        if (read < 0) break;
                        off += read;
                    }
                }
                if (java.util.Arrays.equals(current, wanted)) return false;
            }
            File temp = new File(dir, SCRIPT_NAME + ".tmp");
            try (FileOutputStream out = new FileOutputStream(temp, false)) {
                out.write(wanted);
                out.flush();
            }
            if (!temp.renameTo(target)) {
                try (FileOutputStream out = new FileOutputStream(target, false)) {
                    out.write(wanted);
                    out.flush();
                }
                temp.delete();
            }
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static String startCommand(Context context) {
        File script = new File(context.getFilesDir(), SCRIPT_NAME);
        String path = script.getAbsolutePath();
        return "SCRIPT=" + shellQuote(path) + "\n"
                + "PIDFILE=" + PID_FILE + "\n"
                + "if [ ! -f \"$SCRIPT\" ]; then echo START_FAILED; exit 0; fi\n"
                + "chmod 700 \"$SCRIPT\" 2>/dev/null\n"
                + "if [ -f \"$PIDFILE\" ]; then\n"
                + "  P=$(cat \"$PIDFILE\" 2>/dev/null)\n"
                + "  if [ -n \"$P\" ] && kill -0 \"$P\" 2>/dev/null; then echo \"RUNNING:$P\"; exit 0; fi\n"
                + "fi\n"
                + "if command -v nohup >/dev/null 2>&1; then\n"
                + "  nohup sh \"$SCRIPT\" >/dev/null 2>&1 &\n"
                + "else\n"
                + "  sh \"$SCRIPT\" >/dev/null 2>&1 &\n"
                + "fi\n"
                + "sleep 1\n"
                + "P=$(cat \"$PIDFILE\" 2>/dev/null)\n"
                + "if [ -n \"$P\" ] && kill -0 \"$P\" 2>/dev/null; then echo \"RUNNING:$P\"; else echo START_FAILED; fi\n";
    }

    private static String stopCommand() {
        return "PIDFILE=" + PID_FILE + "\n"
                + "if [ -f \"$PIDFILE\" ]; then\n"
                + "  P=$(cat \"$PIDFILE\" 2>/dev/null)\n"
                + "  if [ -n \"$P\" ] && kill -0 \"$P\" 2>/dev/null; then kill \"$P\" 2>/dev/null; fi\n"
                + "fi\n"
                + "sleep 1\n"
                + "rm -f \"$PIDFILE\"\n"
                + "echo STOPPED\n";
    }

    private static int parseRunning(String output) {
        if (output == null) return 0;
        int marker = output.indexOf("RUNNING:");
        if (marker < 0) return 0;
        int start = marker + "RUNNING:".length();
        int end = start;
        while (end < output.length() && Character.isDigit(output.charAt(end))) end++;
        if (end == start) return 0;
        try {
            return Integer.parseInt(output.substring(start, end));
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static SuResult runSu(String command, long timeoutSeconds) {
        String lastOutput = "";
        for (String su : SU_BINARIES) {
            Process process = null;
            try {
                process = new ProcessBuilder(su, "-c", "sh").redirectErrorStream(true).start();
                try (OutputStream stdin = process.getOutputStream()) {
                    stdin.write(command.getBytes(StandardCharsets.UTF_8));
                    stdin.flush();
                }
                boolean finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
                if (!finished) {
                    process.destroy();
                    continue;
                }
                String output = readAll(process.getInputStream());
                lastOutput = output;
                if (output.contains("Permission denied") || output.contains("not allowed")) continue;
                int code = process.exitValue();
                if (code == 0 || output.contains("RUNNING:") || output.contains("STOPPED")
                        || output.contains("START_FAILED")) {
                    return new SuResult(true, output);
                }
            } catch (Throwable ignored) {
            } finally {
                if (process != null) process.destroy();
            }
        }
        return new SuResult(false, lastOutput);
    }

    private static String readAll(InputStream input) {
        StringBuilder out = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (out.length() > 0) out.append('\n');
                out.append(line);
            }
        } catch (Throwable ignored) {
        }
        return out.toString();
    }

    private static String shellQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    /**
     * The guard is intentionally boring: sleep most of the time, inspect two pid names and two
     * heartbeat mtimes, and only run dumpsys when an actual recovery decision is needed.
     */
    static String buildScript() {
        StringBuilder b = new StringBuilder();
        b.append("#!/system/bin/sh\n");
        b.append("# Tidecross root guard v1. No wake lock, no Java daemon, 60 s poll.\n");
        b.append("PIDFILE=").append(PID_FILE).append('\n');
        b.append("LOGFILE=").append(LOG_FILE).append('\n');
        b.append("INTERVAL=60\n");
        b.append("STALE=300\n");
        b.append("LINKER=").append(LINKER).append('\n');
        b.append("HEALTH=").append(HEALTH).append('\n');
        b.append("LINKER_HB=/data/user/0/com.oplus.linker/files/tidecross_guard_linker.heartbeat\n");
        b.append("HEALTH_HB=/data/user/0/com.heytap.health/files/tidecross_guard_health.heartbeat\n");
        b.append("LINKER_HB_DE=/data/user_de/0/com.oplus.linker/files/tidecross_guard_linker.heartbeat\n");
        b.append("HEALTH_HB_DE=/data/user_de/0/com.heytap.health/files/tidecross_guard_health.heartbeat\n");
        b.append("LINKER_HB_EXT=/storage/emulated/0/Android/data/com.oplus.linker/files/tidecross_guard_linker.heartbeat\n");
        b.append("HEALTH_HB_EXT=/storage/emulated/0/Android/data/com.heytap.health/files/tidecross_guard_health.heartbeat\n");
        b.append("if [ -f \"$PIDFILE\" ]; then\n");
        b.append("  OLD=$(cat \"$PIDFILE\" 2>/dev/null)\n");
        b.append("  if [ -n \"$OLD\" ] && kill -0 \"$OLD\" 2>/dev/null; then exit 0; fi\n");
        b.append("fi\n");
        b.append("echo $$ > \"$PIDFILE\"\n");
        b.append("trap 'rm -f \"$PIDFILE\"; exit 0' TERM INT HUP\n");
        b.append("log() { echo \"$(date '+%m-%d %H:%M:%S') $*\" >> \"$LOGFILE\"; }\n");
        b.append("trim_log() {\n");
        b.append("  [ -f \"$LOGFILE\" ] || return\n");
        b.append("  SZ=$(wc -c < \"$LOGFILE\" 2>/dev/null)\n");
        b.append("  case \"$SZ\" in ''|*[!0-9]*) return;; esac\n");
        b.append("  if [ \"$SZ\" -gt 131072 ]; then\n");
        b.append("    tail -n 400 \"$LOGFILE\" > \"$LOGFILE.tmp\" 2>/dev/null && mv \"$LOGFILE.tmp\" \"$LOGFILE\"\n");
        b.append("  fi\n");
        b.append("}\n");
        b.append("has_pid() {\n");
        b.append("  [ -n \"$(pidof \"$1\" 2>/dev/null)\" ] && return 0\n");
        b.append("  [ -n \"$(pidof \"$1:transport\" 2>/dev/null)\" ]\n");
        b.append("}\n");
        b.append("in_call() {\n");
        b.append("  L=$(dumpsys telephony.registry 2>/dev/null | grep -m1 'mCallState=')\n");
        b.append("  case \"$L\" in *mCallState=0*) return 1;; *mCallState=*) return 0;; *) return 1;; esac\n");
        b.append("}\n");
        b.append("hb_age() {\n");
        b.append("  [ -f \"$1\" ] || { echo 2147483647; return; }\n");
        b.append("  M=$(stat -c %Y \"$1\" 2>/dev/null)\n");
        b.append("  case \"$M\" in ''|*[!0-9]*) echo 2147483647; return;; esac\n");
        b.append("  N=$(date +%s)\n");
        b.append("  [ -n \"$N\" ] || N=0\n");
        b.append("  echo $((N - M))\n");
        b.append("}\n");
        b.append("hb_pick() {\n");
        b.append("  if [ -f \"$1\" ]; then echo \"$1\"; return; fi\n");
        b.append("  if [ -f \"$2\" ]; then echo \"$2\"; return; fi\n");
        b.append("  if [ -f \"$3\" ]; then echo \"$3\"; return; fi\n");
        b.append("  echo \"$1\"\n");
        b.append("}\n");
        b.append("start_pkg() {\n");
        b.append("  monkey -p \"$1\" -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1\n");
        b.append("  if ! has_pid \"$1\"; then am start -a android.intent.action.MAIN -p \"$1\" >/dev/null 2>&1; fi\n");
        b.append("}\n");
        b.append("trim_log\n");
        b.append("log \"root guard started interval=$INTERVAL stale=$STALE\"\n");
        b.append("HBL0=0; [ -f \"$LINKER_HB\" ] && HBL0=1\n");
        b.append("HBLD=0; [ -f \"$LINKER_HB_DE\" ] && HBLD=1\n");
        b.append("HBH0=0; [ -f \"$HEALTH_HB\" ] && HBH0=1\n");
        b.append("HBHD=0; [ -f \"$HEALTH_HB_DE\" ] && HBHD=1\n");
        b.append("HBLX=0; [ -f \"$LINKER_HB_EXT\" ] && HBLX=1\n");
        b.append("HBHX=0; [ -f \"$HEALTH_HB_EXT\" ] && HBHX=1\n");
        b.append("log \"hb files: linker_ce=$HBL0 linker_de=$HBLD linker_ext=$HBLX health_ce=$HBH0 health_de=$HBHD health_ext=$HBHX\"\n");
        b.append("LAST_L=0\n");
        b.append("LAST_H=0\n");
        b.append("BAD_L=0\n");
        b.append("BAD_H=0\n");
        b.append("NOW=$(date +%s)\n");
        b.append("NEXT_L=$((NOW + 180))\n");
        b.append("NEXT_H=$((NOW + 180))\n");
        b.append("TICK=0\n");
        b.append("while true; do\n");
        b.append("  if [ ! -f \"$0\" ]; then log \"guard script removed; exiting\"; break; fi\n");
        b.append("  NOW=$(date +%s)\n");
        b.append("  TICK=$((TICK + 1))\n");
        b.append("  if has_pid \"$LINKER\"; then\n");
        b.append("    HB_FILE=$(hb_pick \"$LINKER_HB\" \"$LINKER_HB_DE\" \"$LINKER_HB_EXT\")\n");
        b.append("    AGE=$(hb_age \"$HB_FILE\")\n");
        b.append("    if [ \"$AGE\" -le \"$STALE\" ]; then\n");
        b.append("      if [ \"$LAST_L\" = \"0\" ]; then log \"linker heartbeat seen age=${AGE}s path=$HB_FILE\"; fi\n");
        b.append("      BAD_L=0; LAST_L=1;\n");
        b.append("    elif [ \"$NEXT_L\" -le \"$NOW\" ]; then\n");
        b.append("      if in_call; then NEXT_L=$((NOW + 60));\n");
        b.append("      else\n");
        b.append("        if [ \"$LAST_L\" = \"1\" ]; then\n");
        b.append("          log \"linker heartbeat stale ${AGE}s; restarting\"\n");
        b.append("          am force-stop \"$LINKER\" >/dev/null 2>&1\n");
        b.append("          sleep 2\n");
        b.append("          start_pkg \"$LINKER\"\n");
        b.append("        else\n");
        b.append("          log \"linker process has no heartbeat yet; not restarting\"\n");
        b.append("        fi\n");
        b.append("        sleep 6\n");
        b.append("        if has_pid \"$LINKER\"; then log \"linker process online\"; else log \"linker start failed\"; fi\n");
        b.append("        LAST_L=0\n");
        b.append("        BAD_L=$((BAD_L + 1))\n");
        b.append("        if [ \"$BAD_L\" -ge 3 ]; then BAD_L=0; NEXT_L=$((NOW + 1800)); else NEXT_L=$((NOW + 300)); fi\n");
        b.append("      fi\n");
        b.append("    fi\n");
        b.append("  else\n");
        b.append("    LAST_L=0\n");
        b.append("    if [ \"$NEXT_L\" -le \"$NOW\" ]; then\n");
        b.append("      if in_call; then NEXT_L=$((NOW + 60));\n");
        b.append("      else\n");
        b.append("        log \"linker not running; starting\"\n");
        b.append("        start_pkg \"$LINKER\"\n");
        b.append("        sleep 6\n");
        b.append("        if has_pid \"$LINKER\"; then log \"linker process online\"; else log \"linker start failed\"; fi\n");
        b.append("        BAD_L=$((BAD_L + 1))\n");
        b.append("        if [ \"$BAD_L\" -ge 3 ]; then BAD_L=0; NEXT_L=$((NOW + 1800)); else NEXT_L=$((NOW + 180)); fi\n");
        b.append("      fi\n");
        b.append("    fi\n");
        b.append("  fi\n");
        b.append("  if has_pid \"$HEALTH\"; then\n");
        b.append("    HB_FILE=$(hb_pick \"$HEALTH_HB\" \"$HEALTH_HB_DE\" \"$HEALTH_HB_EXT\")\n");
        b.append("    AGE=$(hb_age \"$HB_FILE\")\n");
        b.append("    if [ \"$AGE\" -le \"$STALE\" ]; then\n");
        b.append("      if [ \"$LAST_H\" = \"0\" ]; then log \"health heartbeat seen age=${AGE}s path=$HB_FILE\"; fi\n");
        b.append("      BAD_H=0; LAST_H=1;\n");
        b.append("    elif [ \"$NEXT_H\" -le \"$NOW\" ]; then\n");
        b.append("      if in_call; then NEXT_H=$((NOW + 60));\n");
        b.append("      else\n");
        b.append("        if [ \"$LAST_H\" = \"1\" ]; then\n");
        b.append("          log \"health heartbeat stale ${AGE}s; restarting\"\n");
        b.append("          am force-stop \"$HEALTH\" >/dev/null 2>&1\n");
        b.append("          sleep 2\n");
        b.append("          start_pkg \"$HEALTH\"\n");
        b.append("        else\n");
        b.append("          log \"health process has no heartbeat yet; not restarting\"\n");
        b.append("        fi\n");
        b.append("        sleep 6\n");
        b.append("        if has_pid \"$HEALTH\"; then log \"health process online\"; else log \"health start failed\"; fi\n");
        b.append("        LAST_H=0\n");
        b.append("        BAD_H=$((BAD_H + 1))\n");
        b.append("        if [ \"$BAD_H\" -ge 3 ]; then BAD_H=0; NEXT_H=$((NOW + 1800)); else NEXT_H=$((NOW + 300)); fi\n");
        b.append("      fi\n");
        b.append("    fi\n");
        b.append("  else\n");
        b.append("    LAST_H=0\n");
        b.append("    if [ \"$NEXT_H\" -le \"$NOW\" ]; then\n");
        b.append("      if in_call; then NEXT_H=$((NOW + 60));\n");
        b.append("      else\n");
        b.append("        log \"health not running; starting\"\n");
        b.append("        start_pkg \"$HEALTH\"\n");
        b.append("        sleep 6\n");
        b.append("        if has_pid \"$HEALTH\"; then log \"health process online\"; else log \"health start failed\"; fi\n");
        b.append("        BAD_H=$((BAD_H + 1))\n");
        b.append("        if [ \"$BAD_H\" -ge 3 ]; then BAD_H=0; NEXT_H=$((NOW + 1800)); else NEXT_H=$((NOW + 180)); fi\n");
        b.append("      fi\n");
        b.append("    fi\n");
        b.append("  fi\n");
        b.append("  if [ $((TICK % 360)) -eq 0 ]; then trim_log; fi\n");
        b.append("  sleep \"$INTERVAL\"\n");
        b.append("done\n");
        b.append("rm -f \"$PIDFILE\"\n");
        return b.toString();
    }

    private static final class SuResult {
        final boolean ok;
        final String output;

        SuResult(boolean ok, String output) {
            this.ok = ok;
            this.output = output == null ? "" : output;
        }
    }
}
