package org.oppobridge.diagnostic;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Manual update check against the official, unauthenticated GitHub Releases API.
 * No relay, token, automatic download or silent install is involved.
 */
final class TideUpdateChecker {
    static final String RELEASES_PAGE = "https://github.com/afive956/Tidecross/releases";
    private static final String LATEST_API =
            "https://api.github.com/repos/afive956/Tidecross/releases/latest";
    private static final String RELEASE_PREFIX =
            "https://github.com/afive956/Tidecross/releases/";

    interface Callback {
        void onResult(Result result);
    }

    static final class Result {
        final boolean ok;
        final boolean available;
        final String tag;
        final String name;
        final String htmlUrl;
        final String message;
        final String assetUrl;
        final String assetName;
        final long assetSize;
        final String body;

        Result(boolean ok, boolean available, String tag, String name, String htmlUrl, String message) {
            this(ok, available, tag, name, htmlUrl, message, "", "", 0L, "");
        }

        Result(boolean ok, boolean available, String tag, String name, String htmlUrl, String message,
               String assetUrl, String assetName, long assetSize, String body) {
            this.ok = ok;
            this.available = available;
            this.tag = tag;
            this.name = name;
            this.htmlUrl = htmlUrl;
            this.message = message;
            this.assetUrl = assetUrl == null ? "" : assetUrl;
            this.assetName = assetName == null ? "" : assetName;
            this.assetSize = assetSize;
            this.body = body == null ? "" : body;
        }
    }

    private TideUpdateChecker() {
    }

    static void checkAsync(String currentVersion, Callback callback) {
        Thread worker = new Thread(() -> {
            Result result;
            try {
                String body = TideHttp.get(LATEST_API, 512 * 1024, 9000, "application/vnd.github+json");
                JSONObject release = new JSONObject(body);
                String tag = release.optString("tag_name", "").trim();
                String name = release.optString("name", "").trim();
                String url = release.optString("html_url", "").trim();
                if (!url.startsWith(RELEASE_PREFIX)) {
                    url = tag.isEmpty() ? RELEASES_PAGE : RELEASE_PREFIX + "tag/" + tag;
                }
                String assetUrl = "", assetName = "";
                long assetSize = 0L;
                JSONArray assets = release.optJSONArray("assets");
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject a = assets.optJSONObject(i);
                        if (a == null) continue;
                        String n = a.optString("name", "");
                        String u = a.optString("browser_download_url", "");
                        if (n.toLowerCase(java.util.Locale.ROOT).endsWith(".apk") && TideUpdateMirror.isHttps(u)) {
                            assetName = n;
                            assetUrl = u;
                            assetSize = a.optLong("size", 0L);
                            break;
                        }
                    }
                }
                String bodyText = release.optString("body", "");
                if (bodyText.length() > 1500) bodyText = bodyText.substring(0, 1500) + "…";
                int comparison = compareVersions(tag, currentVersion);
                if (parseVersion(tag).length == 0) {
                    result = new Result(false, false, tag, name, url,
                            TideLang.pick("GitHub 返回了无法识别的版本号，请打开 Release 页面确认。", "GitHub returned an unrecognized version; check the Release page."),
                            assetUrl, assetName, assetSize, bodyText);
                } else {
                    result = new Result(true, comparison > 0, tag, name, url, "",
                            assetUrl, assetName, assetSize, bodyText);
                }
            } catch (Throwable error) {
                String raw = error.getMessage() == null ? "" : error.getMessage();
                String message;
                if (raw.contains("403")) {
                    message = TideLang.pick("GitHub 暂时限制了当前网络的未登录请求，请稍后再试或打开发布页查看。", "GitHub is rate-limiting anonymous requests from this network; try later or open the Release page.");
                } else {
                    message = TideLang.pick("检查失败，网络不可用或暂时无法连接 GitHub。请稍后再试或打开发布页查看。", "Check failed: network unavailable or GitHub unreachable. Try later or open the Release page.");
                }
                result = new Result(false, false, "", "", RELEASES_PAGE, message);
            }
            if (callback != null) callback.onResult(result);
        }, "TidecrossUpdateCheck");
        worker.setDaemon(true);
        worker.start();
    }

    /** Numeric dotted comparison; returns 0 for equal/unparseable versions. */
    static int compareVersions(String left, String right) {
        int[] a = parseVersion(left);
        int[] b = parseVersion(right);
        if (a.length == 0 || b.length == 0) return 0;
        int count = Math.max(a.length, b.length);
        for (int i = 0; i < count; i++) {
            int av = i < a.length ? a[i] : 0;
            int bv = i < b.length ? b[i] : 0;
            if (av != bv) return av > bv ? 1 : -1;
        }
        return 0;
    }

    static int[] parseVersion(String version) {
        if (version == null) return new int[0];
        String value = version.trim();
        if (value.startsWith("v") || value.startsWith("V")) value = value.substring(1);
        int end = value.length();
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (!(Character.isDigit(ch) || ch == '.')) {
                end = i;
                break;
            }
        }
        if (end <= 0) return new int[0];
        String[] parts = value.substring(0, end).split("\\.");
        int[] numbers = new int[parts.length];
        try {
            for (int i = 0; i < parts.length; i++) {
                if (parts[i].isEmpty()) return new int[0];
                numbers[i] = Integer.parseInt(parts[i]);
            }
        } catch (NumberFormatException error) {
            return new int[0];
        }
        return numbers;
    }
}
