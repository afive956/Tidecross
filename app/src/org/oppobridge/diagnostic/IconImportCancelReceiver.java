package org.oppobridge.diagnostic;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Internal, non-exported action target for cancelling a running icon pack import. */
public final class IconImportCancelReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent != null && IconImportLiveNotifier.ACTION_CANCEL.equals(intent.getAction())) {
            TideIconPack.requestCancel();
        }
    }
}
