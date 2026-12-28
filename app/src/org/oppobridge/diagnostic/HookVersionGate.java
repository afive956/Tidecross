package org.oppobridge.diagnostic;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Pure host-testable policy that decides whether the reflection hooks may be installed into a
 * host app build.
 *
 * Only host versions that were checked against the real device/APK are allowed:
 *   - OPPO Health 6.13.4   (installed versionName "6.13.4_39b2b02_261224")
 *   - OPPO Linker 17.25.6  (installed versionName "17.25.6")
 *   - InCallUI 17.8.15     (installed versionName "17.8.15")
 * A build with another version is reported as untested and the hooks are skipped instead of
 * blindly installing conflicting mappings. This class has no Android dependencies.
 */
final class HookVersionGate {
    static final String PKG_HEALTH = "com.heytap.health";
    static final String PKG_LINKER = "com.oplus.linker";
    static final String PKG_INCALLUI = "com.android.incallui";

    static final String VERIFIED_HEALTH = "6.13.4";
    static final String VERIFIED_LINKER = "17.25.6";
    static final String VERIFIED_INCALLUI = "17.8.15";

    static final String STATUS_VERIFIED = "verified";
    static final String STATUS_UNTESTED = "untested_version";
    static final String STATUS_MISSING = "missing_version";
    static final String STATUS_UNKNOWN = "unknown_package";

    static final class Decision {
        final boolean allowed;
        final String packageName;
        final String installedVersion;
        final String baseVersion;
        final String verifiedVersion;
        final String status;

        Decision(boolean allowed, String packageName, String installedVersion, String baseVersion,
                 String verifiedVersion, String status) {
            this.allowed = allowed;
            this.packageName = packageName;
            this.installedVersion = installedVersion;
            this.baseVersion = baseVersion;
            this.verifiedVersion = verifiedVersion;
            this.status = status;
        }
    }

    private HookVersionGate() {
    }

    static Map<String, String> verifiedVersions() {
        Map<String, String> map = new LinkedHashMap<>();
        map.put(PKG_HEALTH, VERIFIED_HEALTH);
        map.put(PKG_LINKER, VERIFIED_LINKER);
        map.put(PKG_INCALLUI, VERIFIED_INCALLUI);
        return map;
    }

    static String verifiedVersionFor(String packageName) {
        if (packageName == null) return null;
        switch (packageName) {
            case PKG_HEALTH:
                return VERIFIED_HEALTH;
            case PKG_LINKER:
                return VERIFIED_LINKER;
            case PKG_INCALLUI:
                return VERIFIED_INCALLUI;
            default:
                return null;
        }
    }

    /**
     * Numeric dotted prefix of a host versionName. OPPO Health appends build metadata after an
     * underscore ("6.13.4_39b2b02_261224"); Linker and InCallUI are plain dotted versions.
     */
    static String baseVersion(String rawVersion) {
        if (rawVersion == null) return "";
        String value = rawVersion.trim();
        int end = 0;
        while (end < value.length()) {
            char c = value.charAt(end);
            if ((c >= '0' && c <= '9') || c == '.') {
                end++;
            } else {
                break;
            }
        }
        String base = value.substring(0, end);
        while (base.endsWith(".")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.isEmpty() || !Character.isDigit(base.charAt(0))) return "";
        return base;
    }

    static Decision evaluate(String packageName, String rawVersion) {
        String pkg = packageName == null ? "" : packageName;
        String verified = verifiedVersionFor(pkg);
        String base = baseVersion(rawVersion);
        String raw = rawVersion == null ? "" : rawVersion.trim();
        String status;
        if (verified == null) {
            status = STATUS_UNKNOWN;
        } else if (base.isEmpty()) {
            status = STATUS_MISSING;
        } else if (base.equals(verified)) {
            status = STATUS_VERIFIED;
        } else {
            status = STATUS_UNTESTED;
        }
        return new Decision(STATUS_VERIFIED.equals(status), pkg, raw, base,
                verified == null ? "" : verified, status);
    }

    /** Plain-language label for a reported gate status; unknown values are echoed back. */
    static String displayLabel(String status) {
        if (status == null) return "等待上报";
        switch (status) {
            case STATUS_VERIFIED:
                return "已验证版本";
            case STATUS_UNTESTED:
                return "版本未验证";
            case STATUS_MISSING:
                return "读不到版本";
            case STATUS_UNKNOWN:
                return "未知宿主";
            default:
                return status;
        }
    }
}
