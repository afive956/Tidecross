package org.oppobridge.diagnostic;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Opt-in, local-only archive for notification title/body content.
 *
 * <p>Default off. The service ignores every notification unless the user enabled the archive and
 * granted notification-listener access. Only iPhone-relayed notifications shown by OPPO Linker,
 * plus a marked local test notification, are accepted. Text is masked and truncated before it is
 * written to app-private preferences; raw content is never logged, exported or sent anywhere.</p>
 */
final class TideContentArchive {
    static final String PREFS = "tidecross_content_archive";
    static final String KEY_ENABLED = "enabled";
    static final String KEY_ENTRIES = "entries_json";
    static final String KEY_REVISION = "revision";
    static final String TEST_EXTRA = "tidecross_test_content";
    static final String LINKER_PACKAGE = "com.oplus.linker";
    static final int MAX_ENTRIES = 80;
    static final long RETENTION_MS = 7L * 24L * 60L * 60L * 1000L;
    private static final String TEST_TITLE_PREFIX = "来自 iPhone · 测试";
    private static final Object LOCK = new Object();

    private TideContentArchive() {
    }

    static SharedPreferences prefs(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static boolean isEnabled(Context context) {
        return context != null && prefs(context).getBoolean(KEY_ENABLED, false);
    }

    static void setEnabled(Context context, boolean enabled) {
        synchronized (LOCK) {
            SharedPreferences p = prefs(context);
            p.edit().putBoolean(KEY_ENABLED, enabled)
                    .putLong(KEY_REVISION, p.getLong(KEY_REVISION, 0L) + 1L)
                    .apply();
        }
    }

    static long revision(Context context) {
        return context == null ? 0L : prefs(context).getLong(KEY_REVISION, 0L);
    }

    static boolean hasListenerAccess(Context context) {
        if (context == null) return false;
        try {
            NotificationManager manager = context.getSystemService(NotificationManager.class);
            if (manager != null) {
                return manager.isNotificationListenerAccessGranted(
                        new ComponentName(context, TideContentListenerService.class));
            }
        } catch (Throwable ignored) {
        }
        try {
            String flat = Settings.Secure.getString(context.getContentResolver(),
                    "enabled_notification_listeners");
            return flat != null && flat.contains(context.getPackageName() + "/"
                    + TideContentListenerService.class.getName());
        } catch (Throwable ignored) {
            return false;
        }
    }

    static void openListenerAccessSettings(Context context) {
        try {
            context.startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable ignored) {
        }
    }

    static JSONArray entries(Context context) {
        if (context == null) return new JSONArray();
        try {
            String raw = prefs(context).getString(KEY_ENTRIES, "[]");
            JSONArray stored = new JSONArray(raw == null ? "[]" : raw);
            JSONArray live = new JSONArray();
            long now = System.currentTimeMillis();
            for (int i = 0; i < stored.length(); i++) {
                JSONObject item = stored.optJSONObject(i);
                if (item != null && now - item.optLong("time", 0L) <= RETENTION_MS) live.put(item);
            }
            return live;
        } catch (Throwable ignored) {
            return new JSONArray();
        }
    }

    /**
     * Remove expired records even when no new notification arrives. Called by the UI poller and
     * the listener service so the 7-day retention is enforced independently of new writes.
     */
    static int pruneExpired(Context context) {
        if (context == null) return 0;
        synchronized (LOCK) {
            SharedPreferences p = prefs(context);
            try {
                String raw = p.getString(KEY_ENTRIES, "[]");
                JSONArray stored = new JSONArray(raw == null ? "[]" : raw);
                JSONArray live = new JSONArray();
                long now = System.currentTimeMillis();
                int removed = 0;
                for (int i = 0; i < stored.length(); i++) {
                    JSONObject item = stored.optJSONObject(i);
                    if (item == null || now - item.optLong("time", 0L) > RETENTION_MS) {
                        removed++;
                    } else {
                        live.put(item);
                    }
                }
                if (removed > 0) {
                    p.edit().putString(KEY_ENTRIES, live.toString())
                            .putLong(KEY_REVISION, p.getLong(KEY_REVISION, 0L) + 1L)
                            .apply();
                }
                return removed;
            } catch (Throwable ignored) {
                return 0;
            }
        }
    }

    static void clear(Context context) {
        synchronized (LOCK) {
            SharedPreferences p = prefs(context);
            p.edit().putString(KEY_ENTRIES, "[]")
                    .putLong(KEY_REVISION, p.getLong(KEY_REVISION, 0L) + 1L)
                    .apply();
        }
    }

    /**
     * Returns true when this notification was accepted into the archive. The listener service
     * calls this for every notification, but non-matching packages/content are dropped immediately.
     */
    static boolean archive(Context context, StatusBarNotification sbn) {
        if (context == null || sbn == null || sbn.getNotification() == null) return false;
        if (!isEnabled(context)) return false;
        Notification notification = sbn.getNotification();
        if ((notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return false;
        Bundle extras = notification.extras;
        if (extras == null) return false;
        String title = asString(extras.getCharSequence(Notification.EXTRA_TITLE));
        String text = asString(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (TextUtils.isEmpty(text)) {
            text = asString(extras.getCharSequence(Notification.EXTRA_TEXT));
        }
        String sub = asString(extras.getCharSequence(Notification.EXTRA_SUB_TEXT));
        if (TextUtils.isEmpty(title)) title = sub;
        if (TextUtils.isEmpty(title) && TextUtils.isEmpty(text)) return false;

        String pkg = sbn.getPackageName();
        boolean ownTest = context.getPackageName().equals(pkg)
                && extras.getBoolean(TEST_EXTRA, false)
                && title.startsWith(TEST_TITLE_PREFIX);
        boolean inboundIphone = LINKER_PACKAGE.equals(pkg) && title.contains("来自 iPhone")
                && !sbn.getPackageName().equals(context.getPackageName());
        if (!ownTest && !inboundIphone) return false;

        return store(context, title, text, ownTest ? "test" : "iphone");
    }

    /**
     * Store an outbound candidate only after the service has matched an allowed OPPO Linker
     * outbound metadata event. The event is the confirmation; a local notification alone is not.
     */
    static boolean archiveOutbound(Context context, String title, String text) {
        if (context == null || !isEnabled(context)) return false;
        if (TextUtils.isEmpty(title) && TextUtils.isEmpty(text)) return false;
        return store(context, title, text, "out");
    }

    private static boolean store(Context context, String title, String text, String source) {
        String maskedTitle = TideTextMask.redact(title);
        String maskedText = TideTextMask.redact(text);
        boolean masked = !maskedTitle.equals(title) || !maskedText.equals(text);
        String safeTitle = TideTextMask.truncate(maskedTitle, 160);
        String safeText = TideTextMask.truncate(maskedText, 1000);
        long now = System.currentTimeMillis();

        synchronized (LOCK) {
            SharedPreferences p = prefs(context);
            JSONArray array;
            try {
                String raw = p.getString(KEY_ENTRIES, "[]");
                array = new JSONArray(raw == null ? "[]" : raw);
            } catch (Throwable ignored) {
                array = new JSONArray();
            }
            try {
                // Drop expired records first.
                JSONArray live = new JSONArray();
                for (int i = 0; i < array.length(); i++) {
                    JSONObject old = array.optJSONObject(i);
                    if (old != null && now - old.optLong("time", 0L) <= RETENTION_MS) live.put(old);
                }
                array = live;
                JSONObject last = array.optJSONObject(array.length() - 1);
                if (last != null && now - last.optLong("time", 0L) >= 0L
                        && now - last.optLong("time", 0L) < 1500L
                        && safeTitle.equals(last.optString("title", ""))
                        && safeText.equals(last.optString("text", ""))) {
                    return false;
                }
                JSONObject entry = new JSONObject();
                entry.put("time", now);
                entry.put("title", safeTitle);
                entry.put("text", safeText);
                entry.put("masked", masked);
                entry.put("source", source);
                array.put(entry);
                while (array.length() > MAX_ENTRIES) array.remove(0);
                p.edit().putString(KEY_ENTRIES, array.toString())
                        .putLong(KEY_REVISION, p.getLong(KEY_REVISION, 0L) + 1L)
                        .apply();
                return true;
            } catch (Throwable ignored) {
                return false;
            }
        }
    }

    private static String asString(CharSequence value) {
        return value == null ? "" : value.toString().trim();
    }
}
