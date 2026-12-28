package org.oppobridge.diagnostic;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Restarts the root watchdog after a reboot or an app update when the user opted in. */
public final class RootGuardBootReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!TideRootGuard.isEnabled(context)) return;
        final PendingResult pending = goAsync();
        TideRootGuard.syncAsync(context, () -> pending.finish());
    }
}
