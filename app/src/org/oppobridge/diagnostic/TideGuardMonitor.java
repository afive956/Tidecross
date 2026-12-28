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
    /** A reconnect request that has not reconnected the iPhone within this window is a miss. */
    static final long IPHONE_ATTEMPT_TIMEOUT_MS = 45000L;

    static final String STATE_CONNECTED = "CONNECTED";
    static final String STATE_DISCONNECTED = "DISCONNECTED";
    static final String STATE_CONNECTING = "CONNECTING";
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

    /**
     * The iPhone guard keeps trying for as long as the user enabled it and OPPO Linker reports a
     * bound iPhone. The attempt count is only for backoff and display; it is deliberately not a
     * stop condition.
     */
    static boolean shouldRetryIphone(boolean autoReconnect, boolean knownDevice) {
        return autoReconnect && knownDevice;
    }

    /**
     * Delay before the next iPhone reconnect attempt. {@code completedAttempts} is the number of
     * reconnect requests already sent for this drop: 5 s initial wait, then 15 s, 30 s, 60 s,
     * 120 s and 300 s.
     */
    static long iphoneBackoffMs(int completedAttempts) {
        switch (completedAttempts) {
            case 0: return 5000L;
            case 1: return 15000L;
            case 2: return 30000L;
            case 3: return 60000L;
            case 4: return 120000L;
            default: return 300000L;
        }
    }
}
