package org.oppobridge.diagnostic;

import java.io.IOException;
import java.lang.reflect.Method;

/** Host-JVM tests for pure logic that needs no device, network or framework services. */
public final class PureLogicTest {
    private static int passed;
    private static int failed;

    private PureLogicTest() {
    }

    public static void main(String[] args) {
        check("newer patch", TideUpdateChecker.compareVersions("v1.2.3", "v1.2.2") == 1);
        check("same version", TideUpdateChecker.compareVersions("v1.2.2", "v1.2.2") == 0);
        check("older version", TideUpdateChecker.compareVersions("v1.1.9", "v1.2.0") == -1);
        check("numeric minor", TideUpdateChecker.compareVersions("v1.10.0", "v1.9.9") == 1);
        check("missing trailing zero", TideUpdateChecker.compareVersions("v1.2", "v1.2.0") == 0);
        check("no v prefix", TideUpdateChecker.compareVersions("1.2.3", "v1.2.2") == 1);
        check("invalid parse length", TideUpdateChecker.parseVersion("bad").length == 0);
        check("parse length", TideUpdateChecker.parseVersion("v1.2.2").length == 3);
        check("suffix parsed as numeric prefix",
                TideUpdateChecker.compareVersions("v1.2.2-rc1", "v1.2.2") == 0);

        check("null redact", TideTextMask.redact(null).equals(""));
        check("empty redact", TideTextMask.redact("").equals(""));
        check("plain text unchanged", TideTextMask.redact("余额 12345678").equals("余额 12345678"));
        check("mobile redacted", TideTextMask.redact("电话 13812345678").equals("电话 ••••••"));
        check("card redacted", TideTextMask.redact("卡号 6222021234567890").equals("卡号 ••••••"));
        check("id redacted",
                TideTextMask.redact("身份证 11010519491231002X").equals("身份证 ••••••"));
        check("otp with hint", TideTextMask.redact("验证码 123456").equals("验证码 ••••••"));
        check("otp without hint", TideTextMask.redact("数字 123456").equals("数字 123456"));
        check("truncate long", TideTextMask.truncate("abcdef", 3).equals("abc…"));
        check("truncate short", TideTextMask.truncate("abc", 5).equals("abc"));

        check("disconnected shown", RecoveryLivePolicy.shouldDisplay("DISCONNECTED", 1L));
        check("connecting shown", RecoveryLivePolicy.shouldDisplay("CONNECTING", 1L));
        check("connected hidden", !RecoveryLivePolicy.shouldDisplay("CONNECTED", 1L));
        check("unknown hidden", !RecoveryLivePolicy.shouldDisplay("UNKNOWN", 1L));
        check("never connected hidden", !RecoveryLivePolicy.shouldDisplay("DISCONNECTED", 0L));

        check("bundle id valid", TideIconPack.validAppId("com.tencent.xin"));
        check("bundle id digits valid", TideIconPack.validAppId("com.example.app2"));
        check("bundle id without dot", !TideIconPack.validAppId("nodot"));
        check("bundle id leading dot", !TideIconPack.validAppId(".com.example"));
        check("bundle id slash", !TideIconPack.validAppId("com/tencent"));
        check("bundle id space", !TideIconPack.validAppId("com.tencent.xin "));
        check("bundle id empty", !TideIconPack.validAppId(""));
        check("bundle id null", !TideIconPack.validAppId(null));

        try {
            TideHttp.get("http://example.com/", 1024, 500, "application/json");
            check("cleartext rejected", false);
        } catch (IOException error) {
            check("cleartext rejected", "HTTPS required".equals(error.getMessage()));
        } catch (Throwable error) {
            check("cleartext rejected", false);
        }

        try {
            Method backoff = WatchGuard.class.getDeclaredMethod("backoffMs", int.class);
            backoff.setAccessible(true);
            long[] expected = {5000L, 15000L, 30000L, 60000L, 120000L, 300000L, 300000L};
            for (int i = 0; i < expected.length; i++) {
                long actual = ((Long) backoff.invoke(null, i)).longValue();
                check("backoff " + i, actual == expected[i]);
            }
        } catch (Throwable error) {
            check("backoff reflection: " + error, false);
        }

        // Hook version gate: only host builds verified on the real device may receive hooks.
        check("gate health verified",
                HookVersionGate.evaluate("com.heytap.health", "6.13.4_39b2b02_261224").allowed);
        check("gate linker verified",
                HookVersionGate.evaluate("com.oplus.linker", "17.25.6").allowed);
        check("gate incallui verified",
                HookVersionGate.evaluate("com.android.incallui", "17.8.15").allowed);
        HookVersionGate.Decision untested = HookVersionGate.evaluate("com.oplus.linker", "17.26.0");
        check("gate untested blocked", !untested.allowed);
        check("gate untested status", HookVersionGate.STATUS_UNTESTED.equals(untested.status));
        check("gate untested verified hint", "17.25.6".equals(untested.verifiedVersion));
        check("gate health other build blocked",
                !HookVersionGate.evaluate("com.heytap.health", "6.13.5_1").allowed);
        check("gate incallui other build blocked",
                !HookVersionGate.evaluate("com.android.incallui", "17.8.16").allowed);
        HookVersionGate.Decision missing = HookVersionGate.evaluate("com.heytap.health", null);
        check("gate missing version blocked",
                !missing.allowed && HookVersionGate.STATUS_MISSING.equals(missing.status));
        HookVersionGate.Decision unknown = HookVersionGate.evaluate("com.example", "1.0");
        check("gate unknown package blocked",
                !unknown.allowed && HookVersionGate.STATUS_UNKNOWN.equals(unknown.status));
        check("gate base health suffix",
                "6.13.4".equals(HookVersionGate.baseVersion("6.13.4_39b2b02_261224")));
        check("gate base linker", "17.25.6".equals(HookVersionGate.baseVersion("17.25.6")));
        check("gate base suffix", "17.25.6".equals(HookVersionGate.baseVersion("17.25.6-beta")));
        check("gate base trailing dot", "17.25.6".equals(HookVersionGate.baseVersion("17.25.6.")));
        check("gate base null", HookVersionGate.baseVersion(null).isEmpty());
        check("gate base non-numeric", HookVersionGate.baseVersion("abc").isEmpty());
        check("gate label verified",
                "已验证版本".equals(HookVersionGate.displayLabel(HookVersionGate.STATUS_VERIFIED)));
        check("gate label untested",
                "版本未验证".equals(HookVersionGate.displayLabel(HookVersionGate.STATUS_UNTESTED)));
        check("gate label unknown string", "x".equals(HookVersionGate.displayLabel("x")));
        check("gate verified versions map", HookVersionGate.verifiedVersions().size() == 3
                && "6.13.4".equals(HookVersionGate.verifiedVersions().get("com.heytap.health")));

        // Local history policy: capacity/retention, trailing windows and keyword matching.
        check("history max entries", TideHistoryPolicy.MAX_ENTRIES == 300);
        check("history retention days", TideHistoryPolicy.RETENTION_DAYS == 30);
        check("history retention ms",
                TideHistoryPolicy.RETENTION_MS == 30L * 24L * 60L * 60L * 1000L);
        long now = 1_800_000_000_000L;
        long day = 24L * 60L * 60L * 1000L;
        check("history not expired recent",
                !TideHistoryPolicy.isExpired(now - 29L * day, now));
        check("history expired old", TideHistoryPolicy.isExpired(now - 31L * day, now));
        check("history expired zero time", TideHistoryPolicy.isExpired(0L, now));
        check("history future not expired", !TideHistoryPolicy.isExpired(now + day, now));
        check("history window all",
                TideHistoryPolicy.inWindow(now - 400L * day, now, TideHistoryPolicy.WINDOW_ALL));
        check("history window day in",
                TideHistoryPolicy.inWindow(now - 3600_000L, now, TideHistoryPolicy.WINDOW_DAY));
        check("history window day out",
                !TideHistoryPolicy.inWindow(now - 25L * 3600_000L, now, TideHistoryPolicy.WINDOW_DAY));
        check("history window week in",
                TideHistoryPolicy.inWindow(now - 6L * day, now, TideHistoryPolicy.WINDOW_WEEK));
        check("history window week out",
                !TideHistoryPolicy.inWindow(now - 8L * day, now, TideHistoryPolicy.WINDOW_WEEK));
        check("history window month in",
                TideHistoryPolicy.inWindow(now - 29L * day, now, TideHistoryPolicy.WINDOW_MONTH));
        check("history window month out",
                !TideHistoryPolicy.inWindow(now - 31L * day, now, TideHistoryPolicy.WINDOW_MONTH));
        check("history window future rejected",
                !TideHistoryPolicy.inWindow(now + day, now, TideHistoryPolicy.WINDOW_WEEK));
        check("history query blank matches all",
                TideHistoryPolicy.matchesQuery("t", "b", "iphone", "  "));
        check("history query null matches all",
                TideHistoryPolicy.matchesQuery(null, null, null, null));
        check("history query case-insensitive title",
                TideHistoryPolicy.matchesQuery("WeChat 微信", "", "", "wechat"));
        check("history query body",
                TideHistoryPolicy.matchesQuery("t", "您的验证码是 654321", "", "验证码"));
        check("history query source", TideHistoryPolicy.matchesQuery("t", "b", "test", "TEST"));
        check("history query no match",
                !TideHistoryPolicy.matchesQuery("微信", "正文", "iphone", "淘宝"));
        check("history query null fields no match",
                !TideHistoryPolicy.matchesQuery(null, null, null, "x"));
        check("history normalize null", "".equals(TideHistoryPolicy.normalizeQuery(null)));
        check("history normalize trim lower",
                "wechat".equals(TideHistoryPolicy.normalizeQuery("  WeChat ")));
        check("history label all",
                "全部".equals(TideHistoryPolicy.windowLabel(TideHistoryPolicy.WINDOW_ALL)));
        check("history label day",
                "24 小时内".equals(TideHistoryPolicy.windowLabel(TideHistoryPolicy.WINDOW_DAY)));
        check("history label week",
                "近 7 天".equals(TideHistoryPolicy.windowLabel(TideHistoryPolicy.WINDOW_WEEK)));
        check("history label month",
                "近 30 天".equals(TideHistoryPolicy.windowLabel(TideHistoryPolicy.WINDOW_MONTH)));
        check("history label unknown", "全部".equals(TideHistoryPolicy.windowLabel(5)));

        // Language resolution: explicit preference wins, otherwise follow the system language.
        check("lang explicit en over zh system", "en".equals(TideLang.resolve("en", "zh")));
        check("lang explicit zh over en system", "zh".equals(TideLang.resolve("zh", "en")));
        check("lang system en", "en".equals(TideLang.resolve("system", "en")));
        check("lang system en region", "en".equals(TideLang.resolve("system", "en-US")));
        check("lang system zh", "zh".equals(TideLang.resolve("system", "zh")));
        check("lang system zh region", "zh".equals(TideLang.resolve("system", "zh-Hans")));
        check("lang system other falls back zh", "zh".equals(TideLang.resolve("system", "fr")));
        check("lang null pref follows system", "en".equals(TideLang.resolve(null, "en-GB")));
        check("lang null system falls back zh", "zh".equals(TideLang.resolve("system", null)));
        check("lang unknown pref follows system zh", "zh".equals(TideLang.resolve("xx", "zh")));

        // In-app update download candidates: official GitHub + optional mirror fallback, HTTPS only.
        String gh = "https://github.com/afive956/Tidecross/releases/download/v1.2.6/Tidecross-v1.2.6.apk";
        String[] mirrorFirst = TideUpdateMirror.candidates(gh, true);
        check("update mirror list size", mirrorFirst.length == TideUpdateMirror.MIRROR_PREFIXES.length + 1);
        check("update mirror first", mirrorFirst[0].startsWith("https://ghfast.top/"));
        check("update official fallback last", gh.equals(mirrorFirst[mirrorFirst.length - 1]));
        String[] officialFirst = TideUpdateMirror.candidates(gh, false);
        check("update official first", gh.equals(officialFirst[0]));
        check("update mirrored second", officialFirst.length > 1 && officialFirst[1].startsWith("https://"));
        check("update non-github https only official",
                TideUpdateMirror.candidates("https://example.com/app.apk", true).length == 1);
        check("update http rejected", TideUpdateMirror.candidates("http://github.com/a.apk", true).length == 0);
        check("update null rejected", TideUpdateMirror.candidates(null, true).length == 0);
        check("update https check", TideUpdateMirror.isHttps("https://a") && !TideUpdateMirror.isHttps("http://a"));
        check("update safe name keeps apk",
                "Tidecross-v1.2.6.apk".equals(TideUpdateMirror.safeFileName("Tidecross-v1.2.6.apk", "fallback.apk")));
        check("update safe name strips path",
                "evil_name.apk".equals(TideUpdateMirror.safeFileName("dir/evil name.apk", "fallback.apk")));
        check("update safe name rejects dots",
                "fallback.apk".equals(TideUpdateMirror.safeFileName("..", "fallback.apk")));
        check("update safe name null",
                "fallback.apk".equals(TideUpdateMirror.safeFileName(null, "fallback.apk")));

        // Process guard heartbeats: online within 45 s, offline otherwise.
        long guardNow = 1000000000L;
        check("guard no heartbeat offline", !TideGuardMonitor.isOnline(0L, guardNow));
        check("guard fresh guardNow online", TideGuardMonitor.isOnline(guardNow, guardNow));
        check("guard 44s online", TideGuardMonitor.isOnline(guardNow - 44000L, guardNow));
        check("guard 45s boundary online", TideGuardMonitor.isOnline(guardNow - 45000L, guardNow));
        check("guard 46s offline", !TideGuardMonitor.isOnline(guardNow - 46000L, guardNow));
        check("guard future timestamp offline", !TideGuardMonitor.isOnline(guardNow + 1000L, guardNow));

        // iPhone link state: unkguardNown without report, stale after 60 s, otherwise connected flag.
        check("iphone link no report unkguardNown", "UNKNOWN".equals(
                TideGuardMonitor.iphoneLinkState(false, 0L, true, guardNow)));
        check("iphone link connected", "CONNECTED".equals(
                TideGuardMonitor.iphoneLinkState(true, guardNow - 1000L, true, guardNow)));
        check("iphone link disconnected", "DISCONNECTED".equals(
                TideGuardMonitor.iphoneLinkState(true, guardNow - 1000L, false, guardNow)));
        check("iphone link 60s still fresh", "CONNECTED".equals(
                TideGuardMonitor.iphoneLinkState(true, guardNow - 60000L, true, guardNow)));
        check("iphone link 61s stale", "STALE".equals(
                TideGuardMonitor.iphoneLinkState(true, guardNow - 61000L, true, guardNow)));
        check("iphone link future unkguardNown", "UNKNOWN".equals(
                TideGuardMonitor.iphoneLinkState(true, guardNow + 1000L, true, guardNow)));

        // iPhone reconnect guard: no hard attempt cap; backoff table (5s, 15s, 30s, 60s, 120s, 300s).
        check("iphone retry needs auto", !TideGuardMonitor.shouldRetryIphone(false, true));
        check("iphone retry needs device", !TideGuardMonitor.shouldRetryIphone(true, false));
        check("iphone retry stays armed", TideGuardMonitor.shouldRetryIphone(true, true));
        check("iphone backoff 0", TideGuardMonitor.iphoneBackoffMs(0) == 5000L);
        check("iphone backoff 1", TideGuardMonitor.iphoneBackoffMs(1) == 15000L);
        check("iphone backoff 2", TideGuardMonitor.iphoneBackoffMs(2) == 30000L);
        check("iphone backoff 3", TideGuardMonitor.iphoneBackoffMs(3) == 60000L);
        check("iphone backoff 4", TideGuardMonitor.iphoneBackoffMs(4) == 120000L);
        check("iphone backoff 5", TideGuardMonitor.iphoneBackoffMs(5) == 300000L);
        check("iphone backoff capped", TideGuardMonitor.iphoneBackoffMs(9) == 300000L);
        check("iphone backoff beyond old cap", TideGuardMonitor.iphoneBackoffMs(1000) == 300000L);
        check("iphone attempt timeout", TideGuardMonitor.IPHONE_ATTEMPT_TIMEOUT_MS == 45000L);

        String rootScript = TideRootGuard.buildScript();
        check("root guard poll interval", rootScript.contains("INTERVAL=60"));
        check("root guard linker heartbeat",
                rootScript.contains("tidecross_guard_linker.heartbeat"));
        check("root guard health heartbeat",
                rootScript.contains("tidecross_guard_health.heartbeat"));
        check("root guard linker external heartbeat",
                rootScript.contains("/storage/emulated/0/Android/data/com.oplus.linker/files/tidecross_guard_linker.heartbeat"));
        check("root guard health external heartbeat",
                rootScript.contains("/storage/emulated/0/Android/data/com.heytap.health/files/tidecross_guard_health.heartbeat"));
        check("root guard skips calls", rootScript.contains("in_call"));
        check("root guard never toggles bluetooth", !rootScript.contains("svc bluetooth"));
        check("root guard never reboots", !rootScript.contains("reboot"));

        System.out.println("TOTAL passed=" + passed + " failed=" + failed);
        if (failed != 0) System.exit(1);
    }

    private static void check(String name, boolean ok) {
        if (ok) {
            passed++;
        } else {
            failed++;
            System.out.println("FAIL " + name);
        }
    }
}
