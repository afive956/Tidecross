package org.oppobridge.diagnostic;

/**
 * Pure, host-testable freshness policy for process-guard heartbeats and the iPhone link state.
 * No Android dependencies.
 */
final class TideGuardMonitor {
    /** Guard processes send a heartbeat every 15 seconds; allow three missed beats. */
    static final long ONLINE_WINDOW_MS = 45000L;
    /** iPhone link state is refreshed every 10 seconds; older reports are treated as stale. */
    static final long IPHONE_STALE_MS = 60000L;

    static final String STATE_CONNECTED = "CONNECTED";
    static final String STATE_DISCONNECTED = "DISCONNECTED";
    static final String STATE_STALE = "STALE";
    static final String STATE_UNKNOWN = "UNKNOWN";

    private TideGuardMonitor() {
    }

    static boolean isOnline(long heartbeatMs, long nowMs) {
        if (heartbeatMs <= 0L) return false;
        long age = nowMs - heartbeatMs;
        return age >= 0L && age <= ONLINE_WINDOW_MS;
    }

    static String iphoneLinkState(boolean hasReport, long reportMs, boolean connected, long nowMs) {
        if (!hasReport || reportMs <= 0L) return STATE_UNKNOWN;
        long age = nowMs - reportMs;
        if (age < 0L) return STATE_UNKNOWN;
        if (age > IPHONE_STALE_MS) return STATE_STALE;
        return connected ? STATE_CONNECTED : STATE_DISCONNECTED;
    }
}
