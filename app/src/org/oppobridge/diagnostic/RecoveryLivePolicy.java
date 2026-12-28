package org.oppobridge.diagnostic;

/**
 * Pure policy for the opt-in Apple Watch recovery live update. No Android types live here so the
 * decision table can be checked without touching the device or manufacturing a watch disconnect.
 */
final class RecoveryLivePolicy {
    private RecoveryLivePolicy() {
    }

    /**
     * Only a real recovery window is eligible: the watch was connected before, the user left
     * automatic reconnection enabled, and the guard is waiting for or performing a reconnect.
     * Connected/idle, initial pairing, permanent pairing rejection and an exhausted retry budget
     * are not ongoing recovery activities and must not occupy Live Updates.
     */
    static boolean shouldDisplay(String state, boolean autoReconnect, int attempts, int maxAttempts,
                                 String reason, long lastConnectedAt) {
        if (lastConnectedAt <= 0L || !autoReconnect) return false;
        if (reason != null && reason.startsWith("pairing_rejected")) return false;
        if ("DISCONNECTED".equals(state)) return attempts >= 0 && attempts < maxAttempts;
        if ("CONNECTING".equals(state)) return attempts >= 0 && attempts <= maxAttempts;
        return false;
    }
}
