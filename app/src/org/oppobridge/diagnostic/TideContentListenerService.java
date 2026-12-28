package org.oppobridge.diagnostic;

import android.app.Notification;
import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Notification-listener endpoint for the optional local content archive.
 *
 * <p>Inbound iPhone content is accepted directly from OPPO Linker's own notification. Outbound
 * content is accepted only after a local notification is matched, by package and short time
 * window, to an allowed outbound event reported by the already-installed OPPO Linker metadata
 * hook. A local notification by itself is never treated as forwarded.</p>
 */
public final class TideContentListenerService extends NotificationListenerService {
    private static final Uri BRIDGE = Uri.parse("content://" + BridgeProvider.AUTHORITY);
    private static final long OUTBOUND_MATCH_DELAY_MS = 1600L;
    private static final long OUTBOUND_EVENT_EARLY_MS = 2500L;
    private static final long OUTBOUND_EVENT_LATE_MS = 1500L;
    private static final long USED_EVENT_TTL_MS = 30000L;
    private static final String OUTBOUND_LABEL_PREFIX = "本机通知 → iPhone：";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Map<String, PendingOutbound> pendingOutbound = new ConcurrentHashMap<>();
    private final Map<String, Long> usedOutboundEvents = new ConcurrentHashMap<>();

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
            if (!TideContentArchive.isEnabled(context)) return;
            if (TideContentArchive.archive(context, sbn)) return;
            considerOutbound(context, sbn);
        } catch (Throwable ignored) {
        }
    }

    private void considerOutbound(Context context, StatusBarNotification sbn) {
        if (sbn == null || sbn.getNotification() == null) return;
        Notification notification = sbn.getNotification();
        if ((notification.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        String pkg = sbn.getPackageName();
        if (TextUtils.isEmpty(pkg) || context.getPackageName().equals(pkg)
                || TideContentArchive.LINKER_PACKAGE.equals(pkg)) return;
        Bundle extras = notification.extras;
        if (extras == null) return;
        if (!isOutboundExperimentEnabled()) return;
        String title = asString(extras.getCharSequence(Notification.EXTRA_TITLE));
        String text = asString(extras.getCharSequence(Notification.EXTRA_BIG_TEXT));
        if (TextUtils.isEmpty(text)) {
            text = asString(extras.getCharSequence(Notification.EXTRA_TEXT));
        }
        if (TextUtils.isEmpty(title) && TextUtils.isEmpty(text)) return;
        String rawKey = sbn.getKey();
        final String key = rawKey == null ? pkg + "|" + System.nanoTime() : rawKey;
        PendingOutbound pending = new PendingOutbound(key, pkg, title, text, System.currentTimeMillis());
        pendingOutbound.put(key, pending);
        handler.postDelayed(() -> verifyOutbound(key, pending), OUTBOUND_MATCH_DELAY_MS);
    }

    private boolean isOutboundExperimentEnabled() {
        try {
            Bundle snapshot = getContentResolver().call(BRIDGE, "get_snapshot", null, null);
            return snapshot != null && snapshot.getBoolean("outbound_unlock", false);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /**
     * Match against metadata events already reported by the OPPO Linker outbound hook. Only the
     * allowed kinds qualify, and an event can be used for at most one local notification.
     */
    private void verifyOutbound(String key, PendingOutbound pending) {
        try {
            if (pendingOutbound.get(key) != pending) return;
            pendingOutbound.remove(key, pending);
            if (!TideContentArchive.isEnabled(this)) return;
            Bundle snapshot = getContentResolver().call(BRIDGE, "get_snapshot", null, null);
            if (snapshot == null || !snapshot.getBoolean("outbound_unlock", false)) return;
            String raw = snapshot.getString("events_json", "[]");
            JSONArray events;
            try {
                events = new JSONArray(raw == null ? "[]" : raw);
            } catch (Throwable ignored) {
                return;
            }
            long now = System.currentTimeMillis();
            for (Map.Entry<String, Long> entry : usedOutboundEvents.entrySet()) {
                if (now - entry.getValue() > USED_EVENT_TTL_MS) usedOutboundEvents.remove(entry.getKey());
            }
            String wantedLabel = OUTBOUND_LABEL_PREFIX + pending.pkg;
            for (int i = 0; i < events.length(); i++) {
                JSONObject event = events.optJSONObject(i);
                if (event == null || !"out".equals(event.optString("category", ""))) continue;
                String kind = event.optString("kind", "");
                if (!"outbound_native".equals(kind) && !"outbound_forced".equals(kind)) continue;
                long time = event.optLong("time", 0L);
                if (time < pending.capturedAt - OUTBOUND_EVENT_EARLY_MS) continue;
                if (time > pending.capturedAt + OUTBOUND_EVENT_LATE_MS) continue;
                if (!wantedLabel.equals(event.optString("label", ""))) continue;
                String eventKey = wantedLabel + "|" + time + "|" + kind;
                if (usedOutboundEvents.containsKey(eventKey)) continue;
                usedOutboundEvents.put(eventKey, time);
                TideContentArchive.archiveOutbound(getApplicationContext(), pending.title, pending.text);
                break;
            }
        } catch (Throwable ignored) {
        }
    }

    private static String asString(CharSequence value) {
        return value == null ? "" : value.toString().trim();
    }

    private static final class PendingOutbound {
        final String key;
        final String pkg;
        final String title;
        final String text;
        final long capturedAt;

        PendingOutbound(String key, String pkg, String title, String text, long capturedAt) {
            this.key = key;
            this.pkg = pkg;
            this.title = title;
            this.text = text;
            this.capturedAt = capturedAt;
        }
    }
}
