package org.oppobridge.diagnostic;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Small, user-triggered probe for Android's public Live Updates API. No OPPO internal class,
 * hidden setting or third-party SDK is used. The new platform types are called reflectively so
 * the rest of the app can still be built against Android 14/API 34; every call is gated by the
 * runtime API level and method lookup below.
 */
final class NativeLiveNotifications {
    static final String CHANNEL = "tidecross_live_update_probe";
    static final int ID = 8802;
    static final long DURATION_MS = 60000L;
    static final String SHORT_TEXT = "探测中";

    private static final int API_ANDROID_16 = 36;
    private static final String PROMOTION_SETTINGS_ACTION =
            "android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS";

    private NativeLiveNotifications() {
    }

    /** Build.VERSION_CODES.BAKLAVA-era APIs; API 36 GA lacks the request setter. */
    static boolean isPlatformCapable() {
        return Build.VERSION.SDK_INT >= API_ANDROID_16
                && hasMethod(Notification.Builder.class, "setRequestPromotedOngoing", boolean.class)
                && hasMethod(NotificationManager.class, "canPostPromotedNotifications");
    }

    /** NotificationManager.canPostPromotedNotifications(): permission + user's Live Updates toggle. */
    static boolean canPostPromoted(Context context) {
        if (!isPlatformCapable()) return false;
        try {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm == null) return false;
            Object value = nm.getClass().getMethod("canPostPromotedNotifications").invoke(nm);
            return Boolean.TRUE.equals(value);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Explicit user action only. Posts a short-lived, ongoing probe on a low-importance channel. */
    static void postProbe(Context context) throws Exception {
        if (!isPlatformCapable()) throw new IllegalStateException("原生实时通知接口不可用");
        NotificationManager nm = context.getSystemService(NotificationManager.class);
        if (nm == null) throw new IllegalStateException("通知服务不可用");
        NotificationChannel channel = new NotificationChannel(CHANNEL, "汐渡 · 原生实时通知探测",
                NotificationManager.IMPORTANCE_LOW);
        channel.setDescription("用户主动触发的 60 秒 Android Live Updates 探测，不创建常驻服务。");
        channel.setShowBadge(false);
        nm.createNotificationChannel(channel);

        int statIcon = context.getResources().getIdentifier("ic_stat_tidecross", "drawable", context.getPackageName());
        if (statIcon == 0) statIcon = android.R.drawable.stat_notify_sync;
        Intent open = new Intent(context, DiagnosticActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent tap = PendingIntent.getActivity(context, ID, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        // Start with the standard allowed style. ProgressStyle is applied reflectively below.
        Notification.Builder builder = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(statIcon)
                .setContentTitle("正在探测 Android 实时通知")
                .setContentText("公共 Live Updates 通道 · 60 秒后自动撤回")
                .setSubText("汐渡 · 本地能力探测")
                .setOngoing(true)
                .setAutoCancel(false)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setColor(Color.rgb(20, 126, 221))
                .setColorized(false)
                .setContentIntent(tap)
                .setTimeoutAfter(DURATION_MS);

        Object progressStyle = Class.forName("android.app.Notification$ProgressStyle")
                .getConstructor().newInstance();
        invoke(progressStyle, "setProgressIndeterminate", boolean.class, true);
        invoke(progressStyle, "setStyledByProgress", boolean.class, false);
        invoke(progressStyle, "setProgressTrackerIcon", Icon.class, Icon.createWithResource(context, statIcon));
        builder.setStyle((Notification.Style) progressStyle);
        invoke(builder, "setShortCriticalText", String.class, SHORT_TEXT);
        invoke(builder, "setRequestPromotedOngoing", boolean.class, true);

        Notification notification = builder.build();
        nm.notify(ID, notification);
    }

    static void cancelProbe(Context context) {
        try {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm != null) nm.cancel(ID);
        } catch (Throwable ignored) {
        }
    }

    static boolean hasActive(Context context, int id) {
        try {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm == null) return false;
            StatusBarNotification[] active = nm.getActiveNotifications();
            if (active == null) return false;
            for (StatusBarNotification item : active) {
                if (item.getId() == id && context.getPackageName().equals(item.getPackageName())) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    static State inspect(Context context) {
        return inspect(context, ID);
    }

    static State inspect(Context context, int id) {
        State state = new State();
        try {
            NotificationManager nm = context.getSystemService(NotificationManager.class);
            if (nm == null) return state;
            StatusBarNotification[] active = nm.getActiveNotifications();
            if (active == null) return state;
            for (StatusBarNotification item : active) {
                if (item.getId() != id || !context.getPackageName().equals(item.getPackageName())) continue;
                state.active = true;
                Notification n = item.getNotification();
                if (n == null) break;
                state.flags = n.flags;
                int promotedFlag = promotedFlag();
                state.promoted = promotedFlag != 0 && (n.flags & promotedFlag) != 0;
                try {
                    Object value = invoke(n, "hasPromotableCharacteristics");
                    state.promotable = Boolean.TRUE.equals(value);
                } catch (Throwable ignored) {
                }
                try {
                    Object value = invoke(n, "isRequestPromotedOngoing");
                    state.requested = Boolean.TRUE.equals(value);
                } catch (Throwable ignored) {
                }
                break;
            }
        } catch (Throwable ignored) {
        }
        return state;
    }

    /** Opens the platform's per-app Live Updates settings, falling back to app notification settings. */
    static boolean openPromotionSettings(Context context) {
        boolean started = open(context, new Intent(PROMOTION_SETTINGS_ACTION)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName()));
        if (started) return true;
        return open(context, new Intent("android.settings.APP_NOTIFICATION_SETTINGS")
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.getPackageName()));
    }

    private static boolean open(Context context, Intent intent) {
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static int promotedFlag() {
        try {
            Field field = Notification.class.getField("FLAG_PROMOTED_ONGOING");
            return field.getInt(null);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static boolean hasMethod(Class<?> owner, String name, Class<?>... args) {
        try {
            owner.getMethod(name, args);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Object invoke(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Method method = target.getClass().getMethod(name, types);
        return method.invoke(target, args);
    }

    private static Object invoke(Object target, String name, Class<?> type, Object arg) throws Exception {
        return invoke(target, name, new Class<?>[]{type}, arg);
    }

    private static Object invoke(Object target, String name) throws Exception {
        return target.getClass().getMethod(name).invoke(target);
    }

    static final class State {
        boolean active;
        boolean promoted;
        boolean promotable;
        boolean requested;
        int flags;
    }
}
