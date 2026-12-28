package org.oppobridge.diagnostic;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Durable hand-off for iPhone link reports from the OPPO Linker process to the companion app.
 *
 * <p>The reconnect loop must never wait for Tidecross. A report is appended to a small file in
 * OPPO Linker's private data first, then a worker thread delivers the queued reports through the
 * ContentProvider when the companion process is available. If Tidecross is killed or frozen, the
 * reconnect loop still runs and the reports are kept until the app comes back. Only connection
 * state, time, attempt count and source are stored; no device names, addresses or notification
 * content are included.
 */
final class TideIphoneReportQueue {
    private static final String FILE_NAME = "tidecross_iphone_reports.json";
    private static final String TAG = "TideIphoneReports";
    private static final long RETRY_MS = 15000L;
    private static final long MAX_AGE_MS = 30L * 24L * 60L * 60L * 1000L;
    private static final int MAX_PENDING = 120;
    private static final Object LOCK = new Object();
    private static final AtomicBoolean STARTED = new AtomicBoolean(false);
    private static final ArrayList<Report> PENDING = new ArrayList<>();

    private static boolean loaded;
    private static long nextId = 1L;
    private static boolean warned;

    private TideIphoneReportQueue() {
    }

    static void start() {
        if (!STARTED.compareAndSet(false, true)) return;
        Thread worker = new Thread(TideIphoneReportQueue::loop, "Tide-IphoneReports");
        worker.setDaemon(true);
        worker.start();
    }

    /**
     * Queue one report. Returns false only when the Linker process has no usable Context yet; the
     * reconnect loop treats that like the old best-effort report and retries on a later tick.
     */
    static boolean enqueue(String state, long time, int attempts, String source) {
        if (state == null || state.isEmpty()) return false;
        Context context = WatchDiagnosticModule.appContext();
        if (context == null) return false;
        start();
        synchronized (LOCK) {
            loadLocked(context);
            pruneLocked(System.currentTimeMillis());
            // Periodic state refreshes would otherwise fill the outbox while the app is dead.
            // Keep only the newest report for an unchanged state / attempt count; transitions and
            // attempt increments are still preserved in order.
            if (!PENDING.isEmpty()) {
                Report last = PENDING.get(PENDING.size() - 1);
                if (last.state.equals(state) && last.attempts == attempts) {
                    PENDING.remove(PENDING.size() - 1);
                }
            }
            PENDING.add(new Report(nextId++, state, time, attempts,
                    source == null ? "" : source));
            while (PENDING.size() > MAX_PENDING) PENDING.remove(0);
            saveLocked(context);
            LOCK.notifyAll();
        }
        return true;
    }

    private static void loop() {
        while (true) {
            try {
                Context context = WatchDiagnosticModule.appContext();
                if (context == null) {
                    synchronized (LOCK) {
                        LOCK.wait(RETRY_MS);
                    }
                    continue;
                }
                Report next;
                synchronized (LOCK) {
                    loadLocked(context);
                    pruneLocked(System.currentTimeMillis());
                    if (PENDING.isEmpty()) {
                        LOCK.wait(RETRY_MS);
                        continue;
                    }
                    next = PENDING.get(0);
                }
                if (!deliver(context, next)) {
                    synchronized (LOCK) {
                        LOCK.wait(RETRY_MS);
                    }
                    continue;
                }
                synchronized (LOCK) {
                    for (int i = 0; i < PENDING.size(); i++) {
                        if (PENDING.get(i).id == next.id) {
                            PENDING.remove(i);
                            break;
                        }
                    }
                    saveLocked(context);
                }
            } catch (InterruptedException stopped) {
                return;
            } catch (Throwable error) {
                try {
                    Thread.sleep(RETRY_MS);
                } catch (InterruptedException stopped) {
                    return;
                }
            }
        }
    }

    private static boolean deliver(Context context, Report report) {
        try {
            Bundle data = new Bundle();
            data.putString("state", report.state);
            data.putLong("time", report.time);
            data.putInt("attempts", report.attempts);
            data.putString("source", report.source);
            Bundle reply = context.getContentResolver().call(
                    Uri.parse("content://" + WatchGuard.AUTHORITY), "report_iphone_link",
                    null, data);
            return reply != null && reply.getBoolean("ok", true);
        } catch (Throwable error) {
            if (!warned) {
                warned = true;
                Log.w(TAG, "iPhone report hand-off unavailable; keeping reports queued", error);
            }
            return false;
        }
    }

    private static void loadLocked(Context context) {
        if (loaded) return;
        loaded = true;
        File file = new File(context.getFilesDir(), FILE_NAME);
        if (!file.isFile()) return;
        try (FileInputStream in = new FileInputStream(file);
             BufferedReader reader = new BufferedReader(
                     new InputStreamReader(in, StandardCharsets.UTF_8))) {
            StringBuilder text = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) text.append(line);
            JSONArray array = new JSONArray(text.toString());
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item == null) continue;
                String state = item.optString("state", "");
                if (state.isEmpty()) continue;
                long id = item.optLong("id", nextId++);
                long time = item.optLong("time", 0L);
                if (time <= 0L) continue;
                PENDING.add(new Report(id, state, time, item.optInt("attempts", 0),
                        item.optString("source", "linker")));
                if (id >= nextId) nextId = id + 1L;
            }
            pruneLocked(System.currentTimeMillis());
        } catch (Throwable error) {
            PENDING.clear();
        }
    }

    private static void saveLocked(Context context) {
        try {
            JSONArray array = new JSONArray();
            for (int i = 0; i < PENDING.size(); i++) {
                Report report = PENDING.get(i);
                JSONObject item = new JSONObject();
                item.put("id", report.id);
                item.put("state", report.state);
                item.put("time", report.time);
                item.put("attempts", report.attempts);
                item.put("source", report.source);
                array.put(item);
            }
            try (FileOutputStream out = context.openFileOutput(FILE_NAME, Context.MODE_PRIVATE);
                 OutputStreamWriter writer = new OutputStreamWriter(out, StandardCharsets.UTF_8)) {
                writer.write(array.toString());
            }
        } catch (Throwable ignored) {
        }
    }

    private static void pruneLocked(long now) {
        for (int i = PENDING.size() - 1; i >= 0; i--) {
            if (now - PENDING.get(i).time > MAX_AGE_MS) PENDING.remove(i);
        }
        while (PENDING.size() > MAX_PENDING) PENDING.remove(0);
    }

    private static final class Report {
        final long id;
        final String state;
        final long time;
        final int attempts;
        final String source;

        Report(long id, String state, long time, int attempts, String source) {
            this.id = id;
            this.state = state;
            this.time = time;
            this.attempts = attempts;
            this.source = source;
        }
    }
}
