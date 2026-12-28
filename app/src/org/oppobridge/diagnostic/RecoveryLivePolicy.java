package org.oppobridge.diagnostic;

/**
 * Pure policy for the opt-in Apple Watch connection live update. No Android types live here so
 * the decision table can be checked without touching the device or manufacturing a disconnect.
 *
 * The class keeps its historical name, but now covers the whole real disconnect cycle: the
 * initial "已断开" state, optional automatic retries and a user-initiated connection attempt.
 */
final class RecoveryLivePolicy {
    private RecoveryLivePolicy() {
    }

    /**
     * A previously connected watch is eligible for the entire disconnected/connecting window.
     *
     * Auto-reconnect being off, pairing rejection or an exhausted retry budget must not hide a
     * real disconnection: those are exactly the states in which the user most needs to know the
     * watch is still disconnected. The Live Update ends when the watch actually connects again.
     * Initial pairing (never connected) and connected/idle states are not eligible.
     */
    static boolean shouldDisplay(String state, long lastConnectedAt) {
        if (lastConnectedAt <= 0L) return false;
        return "DISCONNECTED".equals(state) || "CONNECTING".equals(state);
    }
}
