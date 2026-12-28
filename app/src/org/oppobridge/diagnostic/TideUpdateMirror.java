package org.oppobridge.diagnostic;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Pure host-testable helper that turns a GitHub Release asset URL into an ordered list of HTTPS
 * download candidates: the official GitHub URL plus optional third-party mirror prefixes.
 * Mirrors are only tried when the user keeps "prefer domestic mirror" enabled, and the official
 * URL is always kept as the final fallback. No Android dependencies.
 */
final class TideUpdateMirror {
    static final String[] MIRROR_PREFIXES = {
            "https://ghfast.top/",
            "https://ghproxy.net/",
            "https://gh-proxy.com/"
    };

    private TideUpdateMirror() {
    }

    static String[] candidates(String officialUrl, boolean preferMirror) {
        if (!isHttps(officialUrl)) return new String[0];
        List<String> mirrors = new ArrayList<>();
        if (officialUrl.startsWith("https://github.com/")) {
            for (String prefix : MIRROR_PREFIXES) {
                if (isHttps(prefix)) mirrors.add(prefix + officialUrl);
            }
        }
        List<String> ordered = new ArrayList<>();
        if (preferMirror) {
            ordered.addAll(mirrors);
            ordered.add(officialUrl);
        } else {
            ordered.add(officialUrl);
            ordered.addAll(mirrors);
        }
        return ordered.toArray(new String[ordered.size()]);
    }

    static boolean isHttps(String url) {
        return url != null && url.toLowerCase(Locale.ROOT).startsWith("https://");
    }

    /** File name derived from a release asset name or URL path, restricted to a safe charset. */
    static String safeFileName(String name, String fallback) {
        String base = name == null ? "" : name.trim();
        int slash = Math.max(base.lastIndexOf('/'), base.lastIndexOf('\\'));
        if (slash >= 0) base = base.substring(slash + 1);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < base.length(); i++) {
            char c = base.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '.' || c == '_' || c == '-';
            out.append(ok ? c : '_');
        }
        String cleaned = out.toString();
        if (cleaned.isEmpty() || ".".equals(cleaned) || "..".equals(cleaned)) return fallback;
        return cleaned;
    }
}
