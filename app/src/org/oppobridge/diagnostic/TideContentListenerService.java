package org.oppobridge.diagnostic;

import android.content.Context;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Notification-listener endpoint for the optional local content archive.
 *
 * <p>Only iPhone-relayed notifications shown natively by OPPO Linker and a marked local test
 * notification are accepted. The removed OPPO -> iPhone override no longer produces any
 * outbound archive events.</p>
 */
public final class TideContentListenerService extends NotificationListenerService {
    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        try {
            // Enforce retention even if the archive is currently switched off.
            TideContentArchive.pruneExpired(getApplicationContext());
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        try {
            Context context = getApplicationContext();
            TideContentArchive.archive(context, sbn);
        } catch (Throwable ignored) {
        }
    }
}
