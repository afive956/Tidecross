package org.oppobridge.diagnostic;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.Icon;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Short-lived Live Update for a user-initiated icon pack import.
 *
 * This is an activity with a clear start and end, so it fits the platform's ongoing Live Update
 * model. It is deliberately not used for forwarding state, notification history or other passive
 * settings. The standard action is the platform-supported way to let the user cancel the import
 * from the Live Update; remote inputs and custom actions are never attached.
 */
final class IconImportLiveNotifier {
    static final int ID = 8804;
    static final String CHANNEL = "tidecross_icon_import";
    static final String ACTION_CANCEL = "io.github.afive956.tidecross.action.ICON_IMPORT_CANCEL";
    static final long TIMEOUT_MS = 5L * 60L * 1000L;
    private static final AtomicInteger ACTIVE = new AtomicInteger(0);

    private IconImportLiveNotifier() {
    }

    static boolean start(Context context) {
        if (context == null) return false;
        Context app = context.getApplicationContext();
        if (!NativeLiveNotifications.isPlatformCapable()
                || !NativeLiveNotifications.canPostPromoted(app)) {
            return false;
        }
        ACTIVE.incrementAndGet();
        try {
            NotificationManager nm = app.getSystemService(NotificationManager.class);
            if (nm == null) {
                ACTIVE.decrementAndGet();
                return false;
            }
            NotificationChannel channel = new NotificationChannel(CHANNEL, TideLang.pick("汐渡 · 图标包导入", "Tidecross · Icon pack import"),
                    NotificationManager.IMPORTANCE_LOW);
            channel.setDescription(TideLang.pick("导入通知图标包期间的临时实况通知，完成或取消后自动收起。", "Temporary Live Update while importing an icon pack; clears when done or cancelled."));
            channel.setShowBadge(false);
            nm.createNotificationChannel(channel);

            int statIcon = app.getResources().getIdentifier("ic_stat_tidecross", "drawable", app.getPackageName());
            if (statIcon == 0) statIcon = android.R.drawable.stat_notify_sync;
            Intent open = new Intent(app, DiagnosticActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent tap = PendingIntent.getActivity(app, ID, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            Intent cancel = new Intent(app, IconImportCancelReceiver.class).setAction(ACTION_CANCEL);
            PendingIntent cancelIntent = PendingIntent.getBroadcast(app, ID + 1, cancel,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            Notification.Builder builder = new Notification.Builder(app, CHANNEL)
                    .setSmallIcon(statIcon)
                    .setContentTitle(TideLang.pick("正在导入通知图标包", "Importing icon pack"))
                    .setContentText(TideLang.pick("正在读取、裁切并保存到本机；完成后自动收起", "Reading, cropping and saving locally; clears when done"))
                    .setSubText(TideLang.pick("汐渡 · 通知图标包", "Tidecross · Icon pack"))
                    .setOngoing(true)
                    .setAutoCancel(false)
                    .setOnlyAlertOnce(true)
                    .setShowWhen(false)
                    .setCategory(Notification.CATEGORY_PROGRESS)
                    .setColor(Color.rgb(20, 126, 221))
                    .setColorized(false)
                    .setContentIntent(tap)
                    .setTimeoutAfter(TIMEOUT_MS);
            builder.addAction(new Notification.Action.Builder(
                    Icon.createWithResource(app, statIcon), TideLang.pick("取消", "Cancel"), cancelIntent).build());

            Object progressStyle = Class.forName("android.app.Notification$ProgressStyle")
                    .getConstructor().newInstance();
            invoke(progressStyle, "setProgressIndeterminate", boolean.class, true);
            invoke(progressStyle, "setStyledByProgress", boolean.class, false);
            invoke(progressStyle, "setProgressTrackerIcon", Icon.class, Icon.createWithResource(app, statIcon));
            builder.setStyle((Notification.Style) progressStyle);
            invoke(builder, "setShortCriticalText", String.class, TideLang.pick("导入中", "Importing"));
            invoke(builder, "setRequestPromotedOngoing", boolean.class, true);
            nm.notify(ID, builder.build());
            return true;
        } catch (Throwable ignored) {
            // A missing system capability or permission must never break the import itself.
            ACTIVE.decrementAndGet();
            return false;
        }
    }

    static void finish(Context context) {
        if (context == null) return;
        if (ACTIVE.decrementAndGet() > 0) return;
        ACTIVE.set(0);
        try {
            NotificationManager nm = context.getApplicationContext()
                    .getSystemService(NotificationManager.class);
            if (nm != null) nm.cancel(ID);
        } catch (Throwable ignored) {
        }
    }

    private static Object invoke(Object target, String name, Class<?> type, Object arg) throws Exception {
        return target.getClass().getMethod(name, new Class<?>[]{type}).invoke(target, arg);
    }
}
