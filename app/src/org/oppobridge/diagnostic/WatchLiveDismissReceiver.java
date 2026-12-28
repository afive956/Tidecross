package org.oppobridge.diagnostic;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Internal, non-exported action target for the user-visible Watch recovery Live Update. */
public final class WatchLiveDismissReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        long session = intent.getLongExtra(WatchLiveNotifier.EXTRA_SESSION, 0L);
        if (WatchLiveNotifier.ACTION_DISMISSED.equals(action)) {
            WatchLiveNotifier.onDismissed(context.getApplicationContext(), session);
        } else if (WatchLiveNotifier.ACTION_STOP_AUTO.equals(action)) {
            WatchLiveNotifier.onStopAuto(context.getApplicationContext(), session);
        }
    }
}
