package org.oppobridge.diagnostic;

import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

/**
 * Notification-listener endpoint for the optional local content archive.
 *
 * <p>It does not run any archive logic while the user's archive switch is off. The archive class
 * rejects every non-iPhone package/content except its own explicitly marked test notification.</p>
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
            TideContentArchive.archive(getApplicationContext(), sbn);
        } catch (Throwable ignored) {
        }
    }
}
