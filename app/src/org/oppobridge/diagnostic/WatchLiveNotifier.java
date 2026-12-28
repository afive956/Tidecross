package org.oppobridge.diagnostic;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.Icon;
import android.os.SystemClock;

/**
 * App-process bridge from the real WatchGuard reports to a short-lived native Live Update.
 *
 * Only enabled by an explicit user switch. It never invents a disconnect or a recovery state:
 * every publish is driven by report_state() arriving from the OPPO Health hook. The notification
 * is refreshed from the guard heartbeat and automatically expires if that heartbeat disappears.
 * A user dismissal is remembered for the rest of the recovery episode and is never immediately
 * reposted. All callers hold BridgeProvider.LOCK.
 */
final class WatchLiveNotifier {
    static final int ID = 8803;
    static final String CHANNEL = "tidecross_watch_recovery";
    static final String PREF_ENABLED = "watch_live_enabled";
    static final String PREF_SESSION = "watch_live_session";
    static final String PREF_DISMISSED_SESSION = "watch_live_dismissed_session";
    static final String PREF_SEQUENCE = "watch_live_session_seq";
    static final String PREF_SIGNATURE = "watch_live_last_signature";
    static final String PREF_LAST_POST = "watch_live_last_post_elapsed";
    static final String ACTION_DISMISSED = "org.oppobridge.diagnostic.action.WATCH_LIVE_DISMISSED";
    static final String EXTRA_SESSION = "watch_live_session";

    static final String SHORT_TEXT = "恢复中";
    static final long TIMEOUT_MS = 45000L;
    private static final long HEARTBEAT_TOUCH_MS = 10000L;

    private WatchLiveNotifier() {
    }

    /** Refresh the live update after any state/config write. Must be called while holding LOCK. */
    static void refreshLocked(Context context, SharedPreferences p) {
        if (context == null || p == null) return;
        boolean enabled = p.getBoolean(PREF_ENABLED, false);
        long session = p.getLong(PREF_SESSION, 0L);
        if (!enabled) {
            if (session != 0L) stopLocked(context, p);
            return;
        }

        String state = p.getString("state", "UNKNOWN");
        boolean autoReconnect = p.getBoolean("auto_reconnect", true);
        int attempts = p.getInt("attempts", 0);
        String reason = p.getString("reason", "");
        long lastConnectedAt = p.getLong("last_connected_at", 0L);
        boolean ongoingRecovery = RecoveryLivePolicy.shouldDisplay(state, autoReconnect, attempts,
                WatchGuard.MAX_ATTEMPTS, reason, lastConnectedAt);
        if (!ongoingRecovery) {
            if (session != 0L) stopLocked(context, p);
            return;
        }
        if (!NativeLiveNotifications.isPlatformCapable()
                || !NativeLiveNotifications.canPostPromoted(context)) {
            if (session != 0L) stopLocked(context, p);
            return;
        }

        long dismissed = p.getLong(PREF_DISMISSED_SESSION, 0L);
        if (session == 0L) {
            long next = p.getLong(PREF_SEQUENCE, 0L) + 1L;
            session = next;
            p.edit().putLong(PREF_SESSION, session)
                    .putLong(PREF_SEQUENCE, next)
                    .putLong(PREF_DISMISSED_SESSION, 0L)
                    .putString(PREF_SIGNATURE, "")
                    .putLong(PREF_LAST_POST, 0L)
                    .apply();
        } else if (session == dismissed) {
            // The user swiped away/dismissed this recovery's live update. Keep quiet until the
            // recovery episode ends and a later real incident starts a fresh session.
            return;
        }

        long elapsed = SystemClock.elapsedRealtime();
        long lastPost = p.getLong(PREF_LAST_POST, 0L);
        boolean active = NativeLiveNotifications.hasActive(context, ID);
        if (lastPost > 0L && !active) {
            // Removed outside our own cancel path (swipe away, timeout, Force Stop, etc.).
            // Suppress this session instead of fighting the user by reposting.
            p.edit().putLong(PREF_DISMISSED_SESSION, session).apply();
            return;
        }

        String signature = state + ":" + attempts;
        boolean sameContent = signature.equals(p.getString(PREF_SIGNATURE, ""));
        boolean heartbeatDue = lastPost == 0L || elapsed < lastPost
                || elapsed - lastPost >= HEARTBEAT_TOUCH_MS;
        if (active && sameContent && !heartbeatDue) return;

        try {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm == null) return;
            Notification notification = build(context, p, state, attempts, session);
            nm.notify(ID, notification);
            long after = SystemClock.elapsedRealtime();
            p.edit().putString(PREF_SIGNATURE, signature)
                    .putLong(PREF_LAST_POST, after)
                    .apply();
        } catch (Throwable ignored) {
            // Missing permission/system restrictions must never break the guard report path.
            // The next heartbeat retries; the timeout keeps any stale old notification bounded.
        }
    }

    private static Notification build(Context context, SharedPreferences p, String state, int attempts,
                                      long session) throws Exception {
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) throw new IllegalStateException("notifications unavailable");
        NotificationChannel channel = new NotificationChannel(CHANNEL, "汐渡 · Apple Watch 恢复实况",
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("仅在用户开启且 Apple Watch 真实处于自动恢复时显示的原生实时通知。");
        channel.setShowBadge(false);
        nm.createNotificationChannel(channel);

        int statIcon = context.getResources().getIdentifier("ic_stat_tidecross", "drawable", context.getPackageName());
        if (statIcon == 0) statIcon = android.R.drawable.stat_notify_sync;
        int max = WatchGuard.MAX_ATTEMPTS;
        String title = "Apple Watch 正在恢复连接";
        String text;
        if ("CONNECTING".equals(state)) {
            text = attempts > 0
                    ? "OPPO 原生重连进行中 · 已尝试 " + attempts + " / " + max + " 次"
                    : "OPPO 原生连接进行中 · 正在等待结果";
        } else {
            text = "等待 OPPO 原生重连 · 已尝试 " + attempts + " / " + max + " 次";
        }

        Intent open = new Intent(context, DiagnosticActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(context, ID, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Intent dismissed = new Intent(context, WatchLiveDismissReceiver.class)
                .setAction(ACTION_DISMISSED)
                .putExtra(EXTRA_SESSION, session);
        PendingIntent delete = PendingIntent.getBroadcast(context, ID, dismissed,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(statIcon)
                .setContentTitle(title)
                .setContentText(text)
                .setSubText("汐渡 · Apple Watch 守护")
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setColor(Color.rgb(20, 126, 221))
                .setColorized(false)
                .setContentIntent(tap)
                .setDeleteIntent(delete)
                .setTimeoutAfter(TIMEOUT_MS);

        Object progressStyle = Class.forName("android.app.Notification$ProgressStyle")
                .getConstructor().newInstance();
        invoke(progressStyle, "setProgressIndeterminate", boolean.class, true);
        invoke(progressStyle, "setStyledByProgress", boolean.class, false);
        invoke(progressStyle, "setProgressTrackerIcon", Icon.class, Icon.createWithResource(context, statIcon));
        builder.setStyle((Notification.Style) progressStyle);
        invoke(builder, "setShortCriticalText", String.class, SHORT_TEXT);
        invoke(builder, "setRequestPromotedOngoing", boolean.class, true);
        return builder.build();
    }

    /** Clear the current recovery session before cancelling so our own deleteIntent is harmless. */
    private static void stopLocked(Context context, SharedPreferences p) {
        p.edit().putLong(PREF_SESSION, 0L)
                .putString(PREF_SIGNATURE, "")
                .putLong(PREF_LAST_POST, 0L)
                .apply();
        try {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm != null) nm.cancel(ID);
        } catch (Throwable ignored) {
        }
    }

    /** Called by the manifest receiver. A deleteIntent from our own cancel is ignored by session. */
    static void onDismissed(Context context, long session) {
        if (context == null || session <= 0L) return;
        synchronized (BridgeProvider.LOCK) {
            SharedPreferences p = context.getSharedPreferences(BridgeProvider.PREFS, Context.MODE_PRIVATE);
            if (p.getLong(PREF_SESSION, 0L) != session) return;
            if (p.getLong(PREF_DISMISSED_SESSION, 0L) != session) {
                p.edit().putLong(PREF_DISMISSED_SESSION, session).apply();
            }
            try {
                NotificationManager nm = context.getSystemService(NotificationManager.class);
                if (nm != null && NativeLiveNotifications.hasActive(context, ID)) nm.cancel(ID);
            } catch (Throwable ignored) {
            }
        }
    }

    static boolean isCurrentSessionDismissed(Context context) {
        if (context == null) return false;
        synchronized (BridgeProvider.LOCK) {
            SharedPreferences p = context.getSharedPreferences(BridgeProvider.PREFS, Context.MODE_PRIVATE);
            long session = p.getLong(PREF_SESSION, 0L);
            return session != 0L && session == p.getLong(PREF_DISMISSED_SESSION, 0L);
        }
    }

    private static Object invoke(Object target, String name, Class<?> type, Object arg) throws Exception {
        return target.getClass().getMethod(name, new Class<?>[]{type}).invoke(target, arg);
    }
}
