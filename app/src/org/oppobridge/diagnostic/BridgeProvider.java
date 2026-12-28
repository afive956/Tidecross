package org.oppobridge.diagnostic;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Small, explicitly authorized local bridge between the companion app and the hooks running in
 * OPPO Health's :transport process. It is intentionally not a generic file or SQLite provider.
 *
 * Reads of the snapshot and config writes are allowed only to this app's own UID. Reports/config
 * reads and the optional notification icon lookup from the hooks are allowed only to OPPO Health,
 * OPPO Linker and InCallUI UIDs. Exported=true is therefore paired with a runtime caller check on
 * every call() method; unknown methods return null.
 */
public final class BridgeProvider extends ContentProvider {
    static final String AUTHORITY = WatchGuard.AUTHORITY;
    static final String PREFS = "oppowatch_bridge_guard";
    private static final String TARGET_PACKAGE = "com.heytap.health";
    private static final String LINKER_PACKAGE = "com.oplus.linker";
    private static final String INCALLUI_PACKAGE = "com.android.incallui";
    static final Object LOCK = new Object();
    private static final int MAX_EVENTS = TideHistoryPolicy.MAX_ENTRIES;

    @Override
    public boolean onCreate() {
        Context context = getContext();
        if (context != null) {
            try {
                TideRemoteConfig.start(context);
            } catch (Throwable ignored) {
            }
        }
        return context != null;
    }

    private SharedPreferences prefs() {
        Context context = getContext();
        if (context == null) throw new IllegalStateException("provider context unavailable");
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private int uidOf(String packageName) {
        Context context = getContext();
        if (context == null) return -1;
        try {
            return context.getPackageManager().getPackageUid(packageName, 0);
        } catch (Throwable error) {
            return -1;
        }
    }

    private void requireOwnUid() {
        if (Binder.getCallingUid() != Process.myUid()) throw new SecurityException("companion app only");
    }

    private void requireTargetUid() {
        int caller = Binder.getCallingUid();
        if (caller == uidOf(TARGET_PACKAGE)
                || caller == uidOf(LINKER_PACKAGE)
                || caller == uidOf(INCALLUI_PACKAGE)) {
            return;
        }
        throw new SecurityException("OPPO Health / OPPO Linker / InCallUI hooks only");
    }

    private JSONArray loadEvents(SharedPreferences p) {
        try {
            String raw = p.getString("events_json", "[]");
            return new JSONArray(raw == null ? "[]" : raw);
        } catch (Throwable error) {
            return new JSONArray();
        }
    }

    /** Record the latest heartbeat of a guard process (package, pid, timestamp only). */
    private static void putProcessAlive(SharedPreferences p, String pkg, String role, int pid) {
        synchronized (LOCK) {
            try {
                JSONObject all = new JSONObject(p.getString("process_alive_json", "{}"));
                JSONObject record = new JSONObject();
                record.put("time", System.currentTimeMillis());
                record.put("pid", pid);
                record.put("role", role == null ? "" : role);
                all.put(pkg, record);
                p.edit().putString("process_alive_json", all.toString()).apply();
            } catch (Throwable ignored) {
            }
        }
    }

    /** Append bounded, content-free event metadata. Caller must hold LOCK. */
    private void appendEventLocked(SharedPreferences p, String category, String kind, String label,
                                   String detail, boolean forced) {
        appendEventLocked(p, category, kind, label, detail, forced, 0L);
    }

    /**
     * As above, but allow an event that was queued while the app was not running to keep its
     * original report time. Events are kept in chronological order so a later hand-off does not
     * jump over newer events in the list UI.
     */
    private void appendEventLocked(SharedPreferences p, String category, String kind, String label,
                                   String detail, boolean forced, long eventTime) {
        try {
            JSONArray events = loadEvents(p);
            long now = System.currentTimeMillis();
            long stamp = eventTime > 0L ? eventTime : now;
            JSONArray live = new JSONArray();
            for (int i = 0; i < events.length(); i++) {
                JSONObject existing = events.optJSONObject(i);
                if (existing == null) continue;
                if (TideHistoryPolicy.isExpired(existing.optLong("time", 0L), now)) continue;
                live.put(existing);
            }
            events = live;
            JSONObject event = new JSONObject();
            event.put("time", stamp);
            event.put("category", category);
            event.put("kind", kind);
            event.put("label", label == null ? "" : label);
            event.put("detail", detail == null ? "" : detail);
            event.put("forced", forced);
            events.put(event);
            ArrayList<JSONObject> ordered = new ArrayList<>();
            for (int i = 0; i < events.length(); i++) {
                JSONObject item = events.optJSONObject(i);
                if (item != null) ordered.add(item);
            }
            Collections.sort(ordered, (a, b) -> Long.compare(
                    a.optLong("time", 0L), b.optLong("time", 0L)));
            events = new JSONArray();
            for (int i = 0; i < ordered.size(); i++) events.put(ordered.get(i));
            while (events.length() > MAX_EVENTS) events.remove(0);
            p.edit().putString("events_json", events.toString())
                    .putLong("events_revision", p.getLong("events_revision", 0L) + 1L)
                    .apply();
        } catch (Throwable ignored) {
        }
    }

    /** OPPO sometimes invokes the listener twice for one post. Collapse identical metadata in a short window. */
    private boolean isRecentDuplicateLocked(SharedPreferences p, String category, String kind, String label,
                                            String detail, boolean forced) {
        try {
            JSONArray events = loadEvents(p);
            JSONObject last = events.optJSONObject(events.length() - 1);
            if (last == null) return false;
            long age = System.currentTimeMillis() - last.optLong("time", 0L);
            return age >= 0L && age < 1500L
                    && category.equals(last.optString("category"))
                    && kind.equals(last.optString("kind"))
                    && (label == null ? "" : label).equals(last.optString("label"))
                    && (detail == null ? "" : detail).equals(last.optString("detail"))
                    && forced == last.optBoolean("forced", false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (method == null) return null;
        try {
            switch (method) {
                case "get_config": {
                    requireTargetUid();
                    Bundle out = new Bundle();
                    out.putBoolean("auto_reconnect",
                            prefs().getBoolean("auto_reconnect", true));
                    out.putBoolean("iphone_auto_reconnect",
                            prefs().getBoolean("iphone_auto_reconnect", true));
                    out.putBoolean("notification_unlock",
                            prefs().getBoolean("notification_unlock", false));
                    out.putBoolean("call_guard_enabled",
                            prefs().getBoolean("call_guard_enabled", false));
                    out.putBoolean("inbound_allowlist_only",
                            prefs().getBoolean("inbound_allowlist_only", false));
                    out.putStringArrayList("inbound_allow",
                            new ArrayList<>(prefs().getStringSet("inbound_allow", new HashSet<>())));
                    return out;
                }
                case "report_state": {
                    requireTargetUid();
                    if (extras == null) return null;
                    synchronized (LOCK) {
                        SharedPreferences p = prefs();
                        String oldState = p.getString("state", "UNKNOWN");
                        String newState = extras.getString("state", "UNKNOWN");
                        String reason = extras.getString("reason", "");
                        long oldRetry = p.getLong("retry_dispatched", 0L);
                        long newRetry = extras.getLong("retry_dispatched", 0L);
                        long totalRetry = p.getLong("total_retries", 0L);
                        String oldRunId = p.getString("retry_run_id", "");
                        String newRunId = extras.getString("retry_run_id", "");
                        SharedPreferences.Editor editor = p.edit()
                                .putString("state", newState)
                                .putString("reason", reason)
                                .putLong("state_changed_at", extras.getLong("state_changed_at", 0L))
                                .putLong("last_connected_at", extras.getLong("last_connected_at", 0L))
                                .putLong("updated_at", extras.getLong("updated_at", 0L))
                                .putInt("attempts", extras.getInt("attempts", 0))
                                .putLong("retry_dispatched", newRetry);
                        // The OPPO Health :transport guard reports every 5 seconds; that report
                        // doubles as its liveness heartbeat.
                        putProcessAlive(p, TARGET_PACKAGE, "watch", extras.getInt("pid", 0));
                        // retry_dispatched lives in the OPPO Health hook process and restarts at zero
                        // whenever that process restarts. A per-process run id tells that apart from a
                        // simple missed increment so retries are neither dropped nor numbered twice.
                        long retryDelta = 0L;
                        if (newRunId != null && !newRunId.isEmpty() && !newRunId.equals(oldRunId)) {
                            retryDelta = Math.max(0L, newRetry);
                            editor.putString("retry_run_id", newRunId);
                        } else if (newRetry > oldRetry) {
                            retryDelta = newRetry - oldRetry;
                        } else if (newRetry < oldRetry) {
                            retryDelta = Math.max(0L, newRetry);
                        }
                        for (long n = 0; n < retryDelta; n++) {
                            totalRetry++;
                            appendEventLocked(p, "watch", "retry", "重新连接 Apple Watch",
                                    "第 " + totalRetry + " 次自动重连", true);
                        }
                        editor.putLong("total_retries", totalRetry);
                        if (!newState.equals(oldState)) {
                            if ("DISCONNECTED".equals(newState)) {
                                long disconnects = p.getLong("total_disconnects", 0L) + 1L;
                                editor.putLong("total_disconnects", disconnects);
                                appendEventLocked(p, "watch", "disconnected", "Apple Watch 连接断开",
                                        friendlyWatchReason(reason), false);
                            } else if ("CONNECTED".equals(newState)) {
                                boolean reconnected = "DISCONNECTED".equals(oldState) || "CONNECTING".equals(oldState);
                                if (reconnected && !"UNKNOWN".equals(oldState)) {
                                    long recoveries = p.getLong("total_recoveries", 0L) + 1L;
                                    editor.putLong("total_recoveries", recoveries);
                                    appendEventLocked(p, "watch", "connected", "Apple Watch 已重新连接",
                                            "累计恢复 " + recoveries + " 次", false);
                                } else {
                                    appendEventLocked(p, "watch", "connected", "Apple Watch 已连接", "", false);
                                }
                            } else if ("CONNECTING".equals(newState)) {
                                appendEventLocked(p, "watch", "connecting", "正在连接 Apple Watch", "", false);
                            }
                        }
                        editor.apply();
                        WatchLiveNotifier.refreshLocked(getContext(), p);
                    }
                    Bundle ack = new Bundle();
                    ack.putBoolean("ok", true);
                    return ack;
                }
                case "report_event": {
                    requireTargetUid();
                    if (extras == null) return null;
                    String category = extras.getString("category", "");
                    // Only the supplemental iPhone -> OPPO gate reports metadata now.
                    if (!"in".equals(category)) return null;
                    String key = extras.getString("key", "");
                    String status = extras.getString("status", "blocked");
                    String detail = extras.getString("detail", "");
                    // Display-name metadata is separate from the stable raw app ID used by rules.
                    String appName = extras.getString("app_name", "");
                    if (appName != null && !appName.isEmpty()) {
                        TideAppNames.remember(getContext(), key, appName);
                    }
                    synchronized (LOCK) {
                        SharedPreferences p = prefs();
                        boolean forced = "forced".equals(status);
                        String kind = "inbound_" + status;
                        String title = "iPhone 通知：" + key;
                        String message = forced ? "已放行并显示"
                                : ("native".equals(status) ? "按 OPPO 默认规则放行" : "被 OPPO 默认规则拦截");
                        String fullDetail = detail.isEmpty() ? message : message + " · " + detail;
                        if (isRecentDuplicateLocked(p, category, kind, title, fullDetail, forced)) {
                            Bundle duplicateAck = new Bundle();
                            duplicateAck.putBoolean("ok", true);
                            duplicateAck.putBoolean("duplicate", true);
                            return duplicateAck;
                        }
                        SharedPreferences.Editor editor = p.edit();
                        boolean allowed = !"blocked".equals(status);
                        if (allowed) editor.putLong("total_inbound_allowed", p.getLong("total_inbound_allowed", 0L) + 1L);
                        if (forced) editor.putLong("total_inbound_forced", p.getLong("total_inbound_forced", 0L) + 1L);
                        appendEventLocked(p, "in", kind, title, fullDetail, forced);
                        editor.apply();
                    }
                    Bundle ack = new Bundle();
                    ack.putBoolean("ok", true);
                    return ack;
                }
                case "report_hook_status": {
                    requireTargetUid();
                    if (extras == null) return null;
                    String pkg = extras.getString("package", "");
                    if (!HookVersionGate.PKG_HEALTH.equals(pkg)
                            && !HookVersionGate.PKG_LINKER.equals(pkg)
                            && !HookVersionGate.PKG_INCALLUI.equals(pkg)) {
                        return null;
                    }
                    synchronized (LOCK) {
                        SharedPreferences p = prefs();
                        try {
                            JSONObject all = new JSONObject(p.getString("hook_status_json", "{}"));
                            JSONObject record = new JSONObject();
                            record.put("installed_version", extras.getString("installed_version", ""));
                            record.put("verified_version", extras.getString("verified_version", ""));
                            record.put("base_version", extras.getString("base_version", ""));
                            record.put("gate_status", extras.getString("gate_status", ""));
                            record.put("installed", extras.getInt("installed", 0));
                            record.put("missed", extras.getInt("missed", 0));
                            record.put("time", extras.getLong("time", System.currentTimeMillis()));
                            all.put(pkg, record);
                            p.edit().putString("hook_status_json", all.toString()).apply();
                        } catch (Throwable ignored) {
                        }
                    }
                    Bundle ack = new Bundle();
                    ack.putBoolean("ok", true);
                    return ack;
                }
                case "reset_history": {
                    requireOwnUid();
                    synchronized (LOCK) {
                        SharedPreferences p = prefs();
                        p.edit()
                                .putString("events_json", "[]")
                                .putLong("total_retries", 0L)
                                .putLong("total_inbound_allowed", 0L)
                                .putLong("total_inbound_forced", 0L)
                                .putLong("total_recoveries", 0L)
                                .putLong("total_disconnects", 0L)
                                .putLong("events_revision", p.getLong("events_revision", 0L) + 1L)
                                .apply();
                    }
                    Bundle ack = new Bundle();
                    ack.putBoolean("ok", true);
                    return ack;
                }
                case "report_process_alive": {
                    requireTargetUid();
                    if (extras == null) return null;
                    String pkg = extras.getString("package", "");
                    if (!TARGET_PACKAGE.equals(pkg)
                            && !LINKER_PACKAGE.equals(pkg)
                            && !INCALLUI_PACKAGE.equals(pkg)) {
                        return null;
                    }
                    putProcessAlive(prefs(), pkg, extras.getString("role", ""),
                            extras.getInt("pid", 0));
                    Bundle ack = new Bundle();
                    ack.putBoolean("ok", true);
                    return ack;
                }
                case "report_iphone_link": {
                    requireTargetUid();
                    if (extras == null) return null;
                    String state = extras.getString("state", "");
                    if (!TideGuardMonitor.STATE_CONNECTED.equals(state)
                            && !TideGuardMonitor.STATE_DISCONNECTED.equals(state)
                            && !TideGuardMonitor.STATE_CONNECTING.equals(state)) {
                        return null;
                    }
                    int attempts = extras.getInt("attempts", 0);
                    long reportTime = extras.getLong("time", 0L);
                    synchronized (LOCK) {
                        try {
                            SharedPreferences p = prefs();
                            String oldState = "";
                            int oldAttempts = 0;
                            try {
                                JSONObject old = new JSONObject(p.getString("iphone_link_json", ""));
                                oldState = old.optString("state", "");
                                oldAttempts = old.optInt("attempts", 0);
                            } catch (Throwable ignored) {
                            }
                            JSONObject record = new JSONObject();
                            record.put("state", state);
                            record.put("time", reportTime);
                            record.put("attempts", attempts);
                            record.put("source", extras.getString("source", ""));
                            p.edit().putString("iphone_link_json", record.toString()).apply();
                            // Connection events for the local history ("最近动态" / iPhone 连接记录).
                            if (TideGuardMonitor.STATE_CONNECTING.equals(state)) {
                                if (attempts > oldAttempts) {
                                    appendEventLocked(p, "iphone", "retry", "重新连接 iPhone",
                                            "第 " + attempts + " 次自动重连", true, reportTime);
                                } else if (!TideGuardMonitor.STATE_CONNECTING.equals(oldState)) {
                                    if (TideGuardMonitor.STATE_CONNECTED.equals(oldState)) {
                                        appendEventLocked(p, "iphone", "disconnected", "iPhone 连接断开",
                                                "OPPO 互联报告断开", false, reportTime);
                                    }
                                    appendEventLocked(p, "iphone", "connecting", "正在重连 iPhone",
                                            "等待 OPPO 互联发起重连", true, reportTime);
                                }
                            } else if (TideGuardMonitor.STATE_CONNECTED.equals(state)) {
                                if (TideGuardMonitor.STATE_DISCONNECTED.equals(oldState)
                                        || TideGuardMonitor.STATE_CONNECTING.equals(oldState)) {
                                    appendEventLocked(p, "iphone", "connected", "iPhone 已重新连接",
                                            "自动重连成功", false, reportTime);
                                } else if (!TideGuardMonitor.STATE_CONNECTED.equals(oldState)) {
                                    appendEventLocked(p, "iphone", "connected", "iPhone 已连接", "",
                                            false, reportTime);
                                }
                            } else if (TideGuardMonitor.STATE_DISCONNECTED.equals(state)) {
                                if (!TideGuardMonitor.STATE_DISCONNECTED.equals(oldState)) {
                                    appendEventLocked(p, "iphone", "disconnected", "iPhone 连接断开",
                                            "OPPO 互联报告断开", false, reportTime);
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                    Bundle ack = new Bundle();
                    ack.putBoolean("ok", true);
                    return ack;
                }
                case "get_snapshot": {
                    requireOwnUid();
                    Bundle out = new Bundle();
                    synchronized (LOCK) {
                        SharedPreferences p = prefs();
                        out.putString("state", p.getString("state", "UNKNOWN"));
                        out.putString("reason", p.getString("reason", ""));
                        out.putLong("state_changed_at", p.getLong("state_changed_at", 0L));
                        out.putLong("last_connected_at", p.getLong("last_connected_at", 0L));
                        out.putLong("updated_at", p.getLong("updated_at", 0L));
                        out.putInt("attempts", p.getInt("attempts", 0));
                        out.putLong("retry_dispatched", p.getLong("retry_dispatched", 0L));
                        out.putBoolean("auto_reconnect", p.getBoolean("auto_reconnect", true));
                        out.putBoolean("iphone_auto_reconnect", p.getBoolean("iphone_auto_reconnect", true));
                        out.putBoolean("watch_live_enabled", p.getBoolean(WatchLiveNotifier.PREF_ENABLED, false));
                        out.putBoolean("call_guard_enabled", p.getBoolean("call_guard_enabled", false));
                        out.putBoolean("notification_unlock", p.getBoolean("notification_unlock", false));
                        out.putLong("total_retries", p.getLong("total_retries", 0L));
                        out.putLong("total_inbound_allowed", p.getLong("total_inbound_allowed", 0L));
                        out.putLong("total_inbound_forced", p.getLong("total_inbound_forced", 0L));
                        out.putLong("total_recoveries", p.getLong("total_recoveries", 0L));
                        out.putLong("total_disconnects", p.getLong("total_disconnects", 0L));
                        out.putString("events_json", p.getString("events_json", "[]"));
                        out.putLong("events_revision", p.getLong("events_revision", 0L));
                        out.putBoolean("inbound_allowlist_only", p.getBoolean("inbound_allowlist_only", false));
                        out.putStringArrayList("inbound_allow",
                                new ArrayList<>(p.getStringSet("inbound_allow", new HashSet<>())));
                        out.putString("hook_status_json", p.getString("hook_status_json", "{}"));
                        out.putString("process_alive_json", p.getString("process_alive_json", "{}"));
                        out.putString("iphone_link_json", p.getString("iphone_link_json", ""));
                    }
                    return out;
                }
                case "set_auto_reconnect": {
                    requireOwnUid();
                    boolean enabled = extras == null || extras.getBoolean("enabled", true);
                    synchronized (LOCK) {
                        SharedPreferences p = prefs();
                        p.edit().putBoolean("auto_reconnect", enabled).apply();
                        WatchLiveNotifier.refreshLocked(getContext(), p);
                    }
                    Bundle out = new Bundle();
                    out.putBoolean("auto_reconnect", enabled);
                    return out;
                }
                case "set_iphone_auto_reconnect": {
                    requireOwnUid();
                    boolean enabled = extras == null || extras.getBoolean("enabled", true);
                    synchronized (LOCK) {
                        prefs().edit().putBoolean("iphone_auto_reconnect", enabled).apply();
                    }
                    Bundle out = new Bundle();
                    out.putBoolean("iphone_auto_reconnect", enabled);
                    return out;
                }
                case "set_watch_live_enabled": {
                    requireOwnUid();
                    boolean enabled = extras != null && extras.getBoolean("enabled", false);
                    synchronized (LOCK) {
                        SharedPreferences p = prefs();
                        p.edit().putBoolean(WatchLiveNotifier.PREF_ENABLED, enabled).apply();
                        WatchLiveNotifier.refreshLocked(getContext(), p);
                    }
                    Bundle out = new Bundle();
                    out.putBoolean("watch_live_enabled", enabled);
                    return out;
                }
                case "set_call_guard_enabled": {
                    requireOwnUid();
                    boolean enabled = extras != null && extras.getBoolean("enabled", false);
                    synchronized (LOCK) {
                        prefs().edit().putBoolean("call_guard_enabled", enabled).apply();
                    }
                    Bundle out = new Bundle();
                    out.putBoolean("call_guard_enabled", enabled);
                    return out;
                }
                case "set_notification_unlock": {
                    requireOwnUid();
                    boolean enabled = extras != null && extras.getBoolean("enabled", false);
                    synchronized (LOCK) {
                        prefs().edit().putBoolean("notification_unlock", enabled).apply();
                    }
                    Bundle out = new Bundle();
                    out.putBoolean("notification_unlock", enabled);
                    return out;
                }
                case "set_inbound_allowlist_only": {
                    requireOwnUid();
                    boolean enabled = extras != null && extras.getBoolean("enabled", false);
                    synchronized (LOCK) {
                        prefs().edit().putBoolean("inbound_allowlist_only", enabled).apply();
                    }
                    Bundle out = new Bundle();
                    out.putBoolean("inbound_allowlist_only", enabled);
                    return out;
                }
                case "set_allow_app": {
                    requireOwnUid();
                    if (extras == null) return null;
                    String direction = extras.getString("direction", "");
                    String key = extras.getString("key", "");
                    boolean allowed = extras.getBoolean("allowed", false);
                    if (!"in".equals(direction) || key == null || key.isEmpty() || key.length() > 200) {
                        Bundle bad = new Bundle();
                        bad.putBoolean("ok", false);
                        bad.putString("error", "invalid app rule");
                        return bad;
                    }
                    boolean safeKey = true;
                    for (int i = 0; i < key.length(); i++) {
                        char c = key.charAt(i);
                        if (c < 0x20 || c == 0x7f) { safeKey = false; break; }
                    }
                    if (!safeKey) {
                        Bundle bad = new Bundle();
                        bad.putBoolean("ok", false);
                        bad.putString("error", "invalid app key");
                        return bad;
                    }
                    String prefKey = "inbound_allow";
                    synchronized (LOCK) {
                        SharedPreferences p = prefs();
                        Set<String> next = new HashSet<>(p.getStringSet(prefKey, new HashSet<>()));
                        if (allowed) next.add(key); else next.remove(key);
                        prefs().edit().putStringSet(prefKey, next).apply();
                    }
                    Bundle out = new Bundle();
                    out.putBoolean("ok", true);
                    out.putBoolean("allowed", allowed);
                    return out;
                }
                case "get_icon_pack_icon": {
                    requireTargetUid();
                    Bundle out = new Bundle();
                    out.putLong("revision", TideIconPack.revision(getContext()));
                    byte[] bytes = TideIconPack.readIconBytes(getContext(), arg);
                    if (bytes != null) out.putByteArray("png", bytes);
                    return out;
                }
                default:
                    return null;
            }
        } catch (SecurityException denied) {
            throw denied;
        } catch (Throwable error) {
            Bundle out = new Bundle();
            out.putBoolean("ok", false);
            out.putString("error", error.getClass().getSimpleName() + ": " + error.getMessage());
            return out;
        }
    }

    private static String friendlyWatchReason(String reason) {
        if (reason == null) return "";
        if (reason.startsWith("peer_disconnected")) return "系统通知手表已断开";
        if (reason.startsWith("panta_failure")) return "OPPO 健康重连没有成功";
        if (reason.equals("request_timeout")) return "等待 OPPO 健康重连超时";
        if (reason.equals("pairing_rejected_no_retry")) return "Apple Watch 拒绝了配对请求，未自动重试";
        if (reason.equals("guard_invoke_failed")) return "发起重连失败";
        return reason.length() > 60 ? reason.substring(0, 60) + "…" : reason;
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs, String sortOrder) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("not a data store");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("not a data store");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("not a data store");
    }
}
