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

/**
 * Small, explicitly authorized local bridge between the companion app and the hooks running in
 * OPPO Health's :transport process. It is intentionally not a generic file or SQLite provider.
 *
 * Reads of the snapshot and config writes are allowed only to this app's own UID. Reports/config
 * reads from the hook are allowed only to OPPO Health's UID. Exported=true is therefore paired
 * with a runtime caller check on every call() method; unknown methods return null.
 */
public final class BridgeProvider extends ContentProvider {
    static final String AUTHORITY = WatchGuard.AUTHORITY;
    private static final String PREFS = "oppowatch_bridge_guard";
    private static final String TARGET_PACKAGE = "com.heytap.health";
    private static final String LINKER_PACKAGE = "com.oplus.linker";
    private static final Object LOCK = new Object();

    @Override
    public boolean onCreate() {
        return getContext() != null;
    }

    private SharedPreferences prefs() {
        Context context = getContext();
        if (context == null) throw new IllegalStateException("provider context unavailable");
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private int targetUid() {
        Context context = getContext();
        if (context == null) return -1;
        try {
            return context.getPackageManager().getPackageUid(TARGET_PACKAGE, 0);
        } catch (Throwable error) {
            return -1;
        }
    }

    private void requireOwnUid() {
        if (Binder.getCallingUid() != Process.myUid()) throw new SecurityException("companion app only");
    }

    private void requireTargetUid() {
        int target = targetUid();
        int caller = Binder.getCallingUid();
        boolean health = target >= 0 && caller == target;
        boolean linker = false;
        Context context = getContext();
        if (!health && context != null) {
            try {
                linker = caller == context.getPackageManager().getPackageUid(LINKER_PACKAGE, 0);
            } catch (Throwable ignored) {
            }
        }
        if (!health && !linker) throw new SecurityException("OPPO Health / OPPO Linker hooks only");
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
                    out.putBoolean("notification_unlock",
                            prefs().getBoolean("notification_unlock", false));
                    out.putBoolean("outbound_unlock",
                            prefs().getBoolean("outbound_unlock", false));
                    return out;
                }
                case "report_state": {
                    requireTargetUid();
                    if (extras == null) return null;
                    synchronized (LOCK) {
                        prefs().edit()
                                .putString("state", extras.getString("state", "UNKNOWN"))
                                .putString("reason", extras.getString("reason", ""))
                                .putLong("state_changed_at", extras.getLong("state_changed_at", 0L))
                                .putLong("last_connected_at", extras.getLong("last_connected_at", 0L))
                                .putLong("updated_at", extras.getLong("updated_at", 0L))
                                .putInt("attempts", extras.getInt("attempts", 0))
                                .putLong("retry_dispatched", extras.getLong("retry_dispatched", 0L))
                                .commit();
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
                        out.putBoolean("notification_unlock", p.getBoolean("notification_unlock", false));
                        out.putBoolean("outbound_unlock", p.getBoolean("outbound_unlock", false));
                    }
                    return out;
                }
                case "set_auto_reconnect": {
                    requireOwnUid();
                    boolean enabled = extras == null || extras.getBoolean("enabled", true);
                    synchronized (LOCK) {
                        prefs().edit().putBoolean("auto_reconnect", enabled).apply();
                    }
                    Bundle out = new Bundle();
                    out.putBoolean("auto_reconnect", enabled);
                    return out;
                }
                case "set_notification_unlock": {
                    requireOwnUid();
                    boolean enabled = extras != null && extras.getBoolean("enabled", false);
                    synchronized (LOCK) {
                        SharedPreferences.Editor editor = prefs().edit().putBoolean("notification_unlock", enabled);
                        // Alpha safety: enabling one direction disables the other to avoid notification echo loops.
                        if (enabled) editor.putBoolean("outbound_unlock", false);
                        editor.apply();
                    }
                    Bundle out = new Bundle();
                    out.putBoolean("notification_unlock", enabled);
                    return out;
                }
                case "set_outbound_unlock": {
                    requireOwnUid();
                    boolean enabled = extras != null && extras.getBoolean("enabled", false);
                    synchronized (LOCK) {
                        SharedPreferences.Editor editor = prefs().edit().putBoolean("outbound_unlock", enabled);
                        if (enabled) editor.putBoolean("notification_unlock", false);
                        editor.apply();
                    }
                    Bundle out = new Bundle();
                    out.putBoolean("outbound_unlock", enabled);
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
