package org.oppobridge.diagnostic;

import java.util.Locale;

/**
 * Pure host-testable policy shared by the local notification content archive and the metadata
 * event history: capacity 300 entries each, 30-day retention, keyword search and time-window
 * filters. Nothing here touches Android, JSON or storage so it can run in the host JVM tests.
 */
final class TideHistoryPolicy {
    static final int MAX_ENTRIES = 300;
    static final int RETENTION_DAYS = 30;
    static final long RETENTION_MS = RETENTION_DAYS * 24L * 60L * 60L * 1000L;

    static final int WINDOW_ALL = 0;
    static final int WINDOW_DAY = 1;
    static final int WINDOW_WEEK = 7;
    static final int WINDOW_MONTH = 30;

    private TideHistoryPolicy() {
    }

    /** Entries with no timestamp or older than the retention span are expired. */
    static boolean isExpired(long entryTime, long now) {
        return entryTime <= 0L || now - entryTime > RETENTION_MS;
    }

    /**
     * True when the entry falls inside the selected trailing window ending at {@code now}.
     * {@link #WINDOW_ALL} matches every timestamp. Future timestamps never match a finite window.
     */
    static boolean inWindow(long entryTime, long now, int windowDays) {
        if (windowDays <= 0) return true;
        long age = now - entryTime;
        if (age < 0L) return false;
        return age <= windowDays * 24L * 60L * 60L * 1000L;
    }

    /** Case-insensitive keyword search over title/body/source; a blank query matches everything. */
    static boolean matchesQuery(String title, String text, String source, String query) {
        String needle = normalizeQuery(query);
        if (needle.isEmpty()) return true;
        String haystack = (title == null ? "" : title) + "\n"
                + (text == null ? "" : text) + "\n"
                + (source == null ? "" : source);
        return haystack.toLowerCase(Locale.ROOT).contains(needle);
    }

    static String normalizeQuery(String query) {
        return query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
    }

    /** Short label used by the filter chips. Unknown windows fall back to "全部". */
    static String windowLabel(int windowDays) {
        switch (windowDays) {
            case WINDOW_DAY:
                return "24 小时内";
            case WINDOW_WEEK:
                return "近 7 天";
            case WINDOW_MONTH:
                return "近 30 天";
            default:
                return "全部";
        }
    }
}
