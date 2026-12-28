package org.oppobridge.diagnostic;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Internal, non-exported deleteIntent target for the user-visible Watch recovery Live Update. */
public final class WatchLiveDismissReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !WatchLiveNotifier.ACTION_DISMISSED.equals(intent.getAction())) return;
        WatchLiveNotifier.onDismissed(context.getApplicationContext(),
                intent.getLongExtra(WatchLiveNotifier.EXTRA_SESSION, 0L));
    }
}
