package org.oppobridge.diagnostic;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * OPLink-Bridge companion UI. A native, dependency-free dashboard for the state and configuration
 * reported by the OPPO Health / OPPO Linker hooks. All text here is newly written for this project.
 */
public final class DiagnosticActivity extends Activity {
    private static final String VERSION_LABEL = "v0.7.1-alpha";
    private static final Uri BRIDGE = Uri.parse("content://" + BridgeProvider.AUTHORITY);
    private static final String[] TAB_NAMES = {"概览", "手表", "通知", "设置"};
    private static final String[] TAB_ICONS = {"◉", "◷", "✦", "⚙"};

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm", Locale.getDefault());
    private final SimpleDateFormat dateClock = new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());

    private boolean dark;
    private int bg, surface, surfaceAlt, text, sub, accent, accentSoft, green, greenSoft, red, redSoft, orange, orangeSoft, divider;
    private int currentTab = 0;
    private ScrollView scroll;
    private LinearLayout content;
    private LinearLayout nav;
    private boolean resumed;
    private boolean updatingSwitch = false;
    private int shownTab = -1;
    private long shownRevision = -1;
    private String shownState = "";
    private boolean shownAuto, shownIn, shownOut;
    private boolean shownAllowBoth, shownInOnly, shownOutOnly;

    private LinearLayout heroCard;
    private TextView heroStatus;
    private TextView heroDetail;

    private final Runnable poller = new Runnable() {
        @Override
        public void run() {
            if (!resumed) return;
            try {
                Snapshot s = readSnapshot();
                if (s == null) {
                    handler.postDelayed(this, 1500L);
                    return;
                }
                if (shownTab != currentTab || s.revision != shownRevision || !s.state.equals(shownState)
                        || s.autoReconnect != shownAuto || s.inbound != shownIn || s.outbound != shownOut
                        || s.allowBoth != shownAllowBoth || s.inboundOnly != shownInOnly || s.outboundOnly != shownOutOnly) {
                    renderCurrent(true);
                } else {
                    applyHero(s);
                }
            } catch (Throwable ignored) {
            }
            handler.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        dark = (getResources().getConfiguration().uiMode & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        setTheme(dark ? android.R.style.Theme_Material_NoActionBar : android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(savedInstanceState);
        initColors();
        Window window = getWindow();
        window.setStatusBarColor(bg);
        window.setNavigationBarColor(surface);
        int flags = window.getDecorView().getSystemUiVisibility();
        if (dark) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        else flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        window.getDecorView().setSystemUiVisibility(flags);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(bg);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        root.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(20), dp(18), dp(20), dp(30));
        scroll.addView(content, new ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        column.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setGravity(Gravity.CENTER);
        nav.setPadding(dp(8), dp(8), dp(8), dp(12));
        nav.setElevation(dp(14));
        GradientDrawable navBg = new GradientDrawable();
        navBg.setColor(surface);
        navBg.setCornerRadii(new float[]{dp(26), dp(26), dp(26), dp(26), 0, 0, 0, 0});
        nav.setBackground(navBg);
        column.addView(nav, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(76)));

        setContentView(root);
        renderCurrent(false);
    }

    private void initColors() {
        if (dark) {
            bg = Color.rgb(12, 16, 22); surface = Color.rgb(23, 29, 39); surfaceAlt = Color.rgb(31, 39, 52);
            text = Color.rgb(241, 245, 250); sub = Color.rgb(153, 166, 184); divider = Color.rgb(45, 55, 70);
            accent = Color.rgb(109, 160, 255); accentSoft = Color.rgb(27, 52, 91);
            green = Color.rgb(63, 201, 151); greenSoft = Color.rgb(18, 62, 51);
            red = Color.rgb(255, 120, 120); redSoft = Color.rgb(73, 30, 36);
            orange = Color.rgb(250, 170, 79); orangeSoft = Color.rgb(75, 51, 22);
        } else {
            bg = Color.rgb(244, 246, 250); surface = Color.WHITE; surfaceAlt = Color.rgb(238, 243, 250);
            text = Color.rgb(20, 25, 34); sub = Color.rgb(98, 109, 125); divider = Color.rgb(229, 234, 241);
            accent = Color.rgb(45, 107, 235); accentSoft = Color.rgb(229, 238, 255);
            green = Color.rgb(10, 142, 99); greenSoft = Color.rgb(222, 246, 236);
            red = Color.rgb(201, 54, 68); redSoft = Color.rgb(253, 230, 233);
            orange = Color.rgb(196, 111, 14); orangeSoft = Color.rgb(255, 239, 216);
        }
    }

    private Snapshot readSnapshot() {
        try {
            Bundle b = getContentResolver().call(BRIDGE, "get_snapshot", null, null);
            return b == null ? null : Snapshot.from(b);
        } catch (Throwable error) {
            return null;
        }
    }

    private void renderCurrent(boolean keepScroll) {
        int oldY = keepScroll && scroll != null ? scroll.getScrollY() : 0;
        content.removeAllViews();
        heroCard = null;
        heroStatus = null;
        heroDetail = null;
        Snapshot s = readSnapshot();
        if (s == null) s = new Snapshot();
        shownTab = currentTab;
        shownRevision = s.revision;
        shownState = s.state;
        shownAuto = s.autoReconnect;
        shownIn = s.inbound;
        shownOut = s.outbound;
        shownAllowBoth = s.allowBoth;
        shownInOnly = s.inboundOnly;
        shownOutOnly = s.outboundOnly;

        addHeader();
        switch (currentTab) {
            case 0: buildOverview(s); break;
            case 1: buildWatch(s); break;
            case 2: buildNotifications(s); break;
            default: buildSettings(s); break;
        }
        buildNav();
        final int restore = oldY;
        scroll.post(() -> scroll.scrollTo(0, restore));
    }

    private void addHeader() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = textView("OPLink-Bridge", 29, text, true);
        titles.addView(title);
        String subline;
        switch (currentTab) {
            case 0: subline = "Apple Watch 与跨设备通知中心"; break;
            case 1: subline = "Apple Watch 连接守护"; break;
            case 2: subline = "iPhone 与 OPPO 通知桥接"; break;
            default: subline = "数据、模块信息与说明"; break;
        }
        TextView subtitle = textView(subline, 14, sub, false);
        titles.addView(subtitle, margins(0, 5, 0, 0));
        row.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView badge = textView(VERSION_LABEL, 12, accent, true);
        badge.setPadding(dp(11), dp(6), dp(11), dp(6));
        badge.setBackground(rounded(accentSoft, 18));
        row.addView(badge);
        content.addView(row);
        content.addView(new Space(this), new LinearLayout.LayoutParams(1, dp(22)));
    }

    // ------------------------------------------------------------------ overview

    private void buildOverview(Snapshot s) {
        addHero(s);

        addSpace(22);
        addLabel("通知桥接");
        LinearLayout bridgeRow = new LinearLayout(this);
        bridgeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        left.rightMargin = dp(6);
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        right.leftMargin = dp(6);
        bridgeRow.addView(miniBridge("iPhone → OPPO", s.inbound, s.totalInboundAllowed, s.totalInboundForced, accent, false), left);
        bridgeRow.addView(miniBridge("OPPO → iPhone", s.outbound, s.totalOutboundAllowed, s.totalOutboundForced, orange, true), right);
        content.addView(bridgeRow);

        addSpace(20);
        addLabel("守护统计");
        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.addView(statTile(String.valueOf(s.totalRetries), "原生重连", orange), weighted(1f, 0, 0));
        stats.addView(statTile(String.valueOf(s.totalRecoveries), "成功恢复", green), weighted(1f, 4, 0));
        stats.addView(statTile(String.valueOf(s.totalDisconnects), "检测断开", red), weighted(1f, 4, 0));
        content.addView(stats);

        addSpace(20);
        addLabel("守护摘要");
        LinearLayout summary = card();
        addInfoRow(summary, "自动重连", s.autoReconnect ? "已开启" : "已关闭", s.autoReconnect ? green : sub);
        addDivider(summary);
        String stateLine = !s.autoReconnect ? "等待开启自动重连" : ("CONNECTED".equals(s.state) ? "守护在线 · 链路正常" :
                ("DISCONNECTED".equals(s.state) ? "已接管，等待后台恢复" : "等待连接状态"));
        addInfoRow(summary, "当前状态", stateLine, "CONNECTED".equals(s.state) ? green : orange);
        addDivider(summary);
        addInfoRow(summary, "当前连续重试", s.attempts + " / " + WatchGuard.MAX_ATTEMPTS, s.attempts == 0 ? sub : orange);
        content.addView(summary);

        addSpace(20);
        addLabel("最近动态");
        LinearLayout recent = card();
        List<Event> events = events(s, null, 5);
        if (events.isEmpty()) emptyState(recent, "暂无动态。触发一次 Apple Watch 连接变化或通知，就会记录在这里。");
        else addEvents(recent, events);
        content.addView(recent);
    }

    private LinearLayout miniBridge(String title, boolean enabled, long allowed, long forced, int tint, boolean outbound) {
        LinearLayout c = card();
        c.setPadding(dp(15), dp(15), dp(15), dp(15));
        TextView name = textView(title, 13, tint, true);
        c.addView(name);
        TextView value = textView(enabled ? (outbound ? "应用名单放行" : "全应用放行") : "OPPO 原生过滤", 19, text, true);
        c.addView(value, margins(0, 8, 0, 0));
        TextView detail = textView(enabled ? ("累计放行 " + allowed + " · 绕过 " + forced) : "本地增强未开启", 12, sub, false);
        c.addView(detail, margins(0, 5, 0, 0));
        return c;
    }

    private LinearLayout statTile(String value, String label, int tint) {
        LinearLayout c = card();
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(6), dp(15), dp(6), dp(14));
        TextView number = textView(value, 26, tint, true);
        number.setGravity(Gravity.CENTER);
        c.addView(number);
        TextView name = textView(label, 12, sub, false);
        name.setGravity(Gravity.CENTER);
        c.addView(name, margins(0, 3, 0, 0));
        return c;
    }

    // ------------------------------------------------------------------ Apple Watch

    private void buildWatch(Snapshot s) {
        addHero(s);

        addSpace(20);
        addLabel("连接守护");
        LinearLayout guard = card();
        guard.addView(switchRow("断线后自动重连", "检测到 Apple Watch 断开时，让 OPPO 健康用自己的原生入口重新连接。", s.autoReconnect,
                (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag("set_auto_reconnect", checked);
                    renderCurrent(true);
                }));
        addDivider(guard);
        TextView desc = textView("连接成功或取消配对时请勿强制接管。掉线后先等 5 秒让 OPPO 自己恢复；若仍断开，守护才会调用其原生 Apple Watch 连接入口。", 13, sub, false);
        desc.setLineSpacing(0f, 1.22f);
        desc.setPadding(dp(2), dp(13), dp(2), dp(2));
        guard.addView(desc);
        content.addView(guard);

        addSpace(20);
        addLabel("恢复策略");
        LinearLayout policy = card();
        addInfoRow(policy, "第一轮等待", "5 秒", text);
        addDivider(policy);
        addInfoRow(policy, "失败退避", "15 / 30 / 60 / 120 / 300 秒", text);
        addDivider(policy);
        addInfoRow(policy, "最多尝试", String.valueOf(WatchGuard.MAX_ATTEMPTS) + " 次", text);
        addDivider(policy);
        addInfoRow(policy, "原生请求超时", "44 秒 · 守护 46.5 秒判定", text);
        content.addView(policy);

        addSpace(20);
        addLabel("守护统计");
        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.addView(statTile(String.valueOf(s.totalRetries), "原生重连", orange), weighted(1f, 0, 0));
        stats.addView(statTile(String.valueOf(s.totalRecoveries), "成功恢复", green), weighted(1f, 4, 0));
        stats.addView(statTile(String.valueOf(s.totalDisconnects), "检测断开", red), weighted(1f, 4, 0));
        content.addView(stats);

        addSpace(20);
        addLabel("手表事件");
        LinearLayout list = card();
        List<Event> events = events(s, "watch", 24);
        if (events.isEmpty()) emptyState(list, "还没有手表连接事件。断开或重新连接 Apple Watch 后会出现在这里。");
        else addEvents(list, events);
        content.addView(list);
    }

    // ------------------------------------------------------------------ notifications

    private void buildNotifications(Snapshot s) {
        boolean both = s.allowBoth;
        LinearLayout notice = new LinearLayout(this);
        notice.setOrientation(LinearLayout.HORIZONTAL);
        notice.setBackground(rounded(both ? greenSoft : (dark ? orangeSoft : Color.rgb(255, 244, 222)), 20));
        notice.setPadding(dp(16), dp(13), dp(16), dp(13));
        TextView warning = textView(both ? "✓" : "!", 18, both ? green : orange, true);
        notice.addView(warning);
        String noticeString = both
                ? "双向同时运行实验已开启：两个方向可以同时启用。OPPO 互联自身内部通知始终被排除，但仍建议只在测试时启用并留意是否出现重复通知。"
                : "两个通知实验默认互斥：开启一个会自动关闭另一个，避免两端通知来回反射形成回环。";
        int noticeColor = both ? green : (dark ? Color.rgb(255, 211, 149) : Color.rgb(127, 78, 18));
        TextView noticeText = textView(noticeString, 13, noticeColor, false);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        nlp.leftMargin = dp(10);
        notice.addView(noticeText, nlp);
        content.addView(notice);

        addSpace(14);
        LinearLayout bothCard = card();
        bothCard.addView(switchRow("高级实验：允许双向同时运行",
                "默认关闭，两个通知实验保持互斥。开启后可以同时启用入站与出站；OPPO 互联自身内部通知仍永不强制外发。请仅在测试时使用，留意通知是否重复或循环。",
                s.allowBoth, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag("set_allow_bidirectional", checked);
                    renderCurrent(true);
                }));
        content.addView(bothCard);

        addSpace(18);
        addLabel("入站 · iPhone → OPPO");
        content.addView(notificationCard(
                s.inbound,
                "iphone",
                "OPPO 互联收到 iPhone 的 ANCS 通知后，先检查总开关，再按 iOS 应用开关过滤。开启后只放行这两处本机布尔判断，通知的解析、图标和名称仍由 OPPO 原生完成。",
                s.totalInboundAllowed, s.totalInboundForced,
                (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag("set_notification_unlock", checked);
                    renderCurrent(true);
                }));
        addSpace(12);
        content.addView(policyCard(s, true));

        addSpace(20);
        addLabel("出站 · OPPO → iPhone");
        content.addView(notificationCard(
                s.outbound,
                "outbound",
                "OPPO 互联把本机通知交给 iPhone 代理前，会检查“来自远端通知”总开关和本机应用名单。开启后只放行这两处本机判断；OPPO 互联自身内部通知始终不强制送出，媒体、进度、摘要、未接来电等原生过滤以及 iPhone 端是否展示仍保留。",
                s.totalOutboundAllowed, s.totalOutboundForced,
                (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag("set_outbound_unlock", checked);
                    renderCurrent(true);
                }));
        addSpace(12);
        content.addView(policyCard(s, false));

        addSpace(20);
        addLabel("通知事件");
        LinearLayout history = card();
        List<Event> events = events(s, "notification", 30);
        if (events.isEmpty()) emptyState(history, "还没有通知事件。放行或拦截一条 iPhone / 本机通知后会出现在这里；只记录应用标识与判定结果，不保存通知正文。");
        else addEvents(history, events);
        content.addView(history);

        TextView privacy = textView("隐私：历史仅保存时间、应用包名/Bundle ID 与“原生允许 / 实验绕过 / 被拦截”结果，不保存通知标题、正文或验证码。最多保留最近 120 条事件。", 12, sub, false);
        privacy.setLineSpacing(0f, 1.2f);
        content.addView(privacy, margins(4, 14, 4, 0));
    }

    private LinearLayout notificationCard(boolean enabled, String kind, String description, long allowed, long forced,
                                          android.widget.CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout c = card();
        String title = "iphone".equals(kind) ? "放行 iPhone 通知" : "放行本机通知到 iPhone";
        c.addView(switchRow(title, enabled ? ("outbound".equals(kind) ? "实验开关已开启 · 名单外普通应用放行" : "实验开关已开启 · 全应用放行") : "实验开关关闭 · 使用 OPPO 原生过滤", enabled, listener));
        TextView desc = textView(description, 13, sub, false);
        desc.setLineSpacing(0f, 1.22f);
        desc.setPadding(dp(2), dp(10), dp(2), dp(2));
        c.addView(desc);
        LinearLayout stats = new LinearLayout(this);
        stats.setOrientation(LinearLayout.HORIZONTAL);
        stats.setPadding(dp(2), dp(14), dp(2), 0);
        stats.addView(chip("累计放行 " + allowed, green, greenSoft));
        stats.addView(chip("绕过拦截 " + forced, accent, accentSoft), margins(8, 0, 0, 0));
        c.addView(stats);
        return c;
    }

    private TextView chip(String value, int fg, int back) {
        TextView t = textView(value, 12, fg, true);
        t.setPadding(dp(10), dp(5), dp(10), dp(5));
        t.setBackground(rounded(back, 14));
        return t;
    }

    /** Per-direction selective policy. Observed identifiers come only from metadata history. */
    private LinearLayout policyCard(Snapshot s, boolean inbound) {
        LinearLayout c = card();
        boolean only = inbound ? s.inboundOnly : s.outboundOnly;
        Set<String> allow = inbound ? s.inboundAllow : s.outboundAllow;
        String title = "仅放行选定应用";
        createSwitchRow(c, title,
                "关闭：方向实验开启时对全部普通应用生效。开启：只强制放行下面勾选的应用，其它应用保持 OPPO 原生判断。OPPO 互联自身内部通知始终不强制。",
                only, (buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setFlag(inbound ? "set_inbound_allowlist_only" : "set_outbound_allowlist_only", checked);
                    renderCurrent(true);
                });
        TextView stateLine = textView(only
                ? "名单模式：留空时不会强制放行任何应用；已选 " + allow.size() + " 个。"
                : "当前为全部应用模式；下面勾选会预存名单，但切换为“仅放行选定应用”后才生效。", 12, only ? accent : sub, false);
        stateLine.setLineSpacing(0f, 1.2f);
        c.addView(stateLine, margins(2, 6, 2, 8));
        Map<String, Integer> observed = observedApps(s, inbound);
        // Keep selected IDs manageable even after history was cleared or their events aged out.
        for (String saved : allow) {
            if (!observed.containsKey(saved)) observed.put(saved, 0);
        }
        if (observed.isEmpty()) {
            emptyState(c, "还没有观察到应用。开启对应方向实验并产生一条通知后，这里会列出应用标识供勾选；只记录元数据。");
        } else {
            for (Map.Entry<String, Integer> entry : observed.entrySet()) {
                addDivider(c);
                LinearLayout row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(dp(1), dp(8), dp(1), dp(8));
                LinearLayout texts = new LinearLayout(this);
                texts.setOrientation(LinearLayout.VERTICAL);
                TextView key = textView(entry.getKey(), 14, text, true);
                key.setMaxLines(1);
                key.setEllipsize(TextUtils.TruncateAt.END);
                texts.addView(key);
                TextView count = textView(entry.getValue() == 0 ? "名单已选 · 暂无近期事件" : "已观察到 " + entry.getValue() + " 次", 12, sub, false);
                texts.addView(count, margins(0, 3, 0, 0));
                row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                Switch sw = new Switch(this);
                sw.setChecked(allow.contains(entry.getKey()));
                sw.setButtonTintList(ColorStateList.valueOf(accent));
                sw.setOnCheckedChangeListener((buttonView, checked) -> {
                    if (updatingSwitch) return;
                    setAppRule(inbound ? "in" : "out", entry.getKey(), checked);
                    renderCurrent(true);
                });
                row.addView(sw);
                c.addView(row);
            }
        }
        return c;
    }

    private void createSwitchRow(LinearLayout parent, String title, String description, boolean checked,
                                 android.widget.CompoundButton.OnCheckedChangeListener listener) {
        parent.addView(switchRow(title, description, checked, listener));
    }

    private Map<String, Integer> observedApps(Snapshot s, boolean inbound) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        String prefix = inbound ? "iPhone 通知：" : "本机通知 → iPhone：";
        List<Event> source = events(s, inbound ? "in" : "out", 120);
        for (Event e : source) {
            if (!e.label.startsWith(prefix)) continue;
            String key = e.label.substring(prefix.length());
            if (key.isEmpty()) continue;
            Integer old = counts.get(key);
            counts.put(key, old == null ? 1 : old + 1);
        }
        return counts;
    }

    // ------------------------------------------------------------------ settings

    private void buildSettings(Snapshot s) {
        addLabel("数据与历史");
        LinearLayout data = card();
        addInfoRow(data, "事件记录", s.events.length() + " / 120 条", text);
        addDivider(data);
        addInfoRow(data, "累计原生重连", s.totalRetries + " 次", text);
        addDivider(data);
        addInfoRow(data, "累计通知放行", (s.totalInboundAllowed + s.totalOutboundAllowed) + " 条", text);
        addDivider(data);
        Button reset = new Button(this);
        reset.setText("清空统计与事件记录");
        reset.setTextSize(15);
        reset.setTextColor(red);
        reset.setAllCaps(false);
        reset.setBackground(rounded(redSoft, 16));
        reset.setOnClickListener(v -> confirmReset());
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        rp.topMargin = dp(14);
        data.addView(reset, rp);
        content.addView(data);

        addSpace(20);
        addLabel("模块信息");
        LinearLayout info = card();
        addInfoRow(info, "应用", "OPLink-Bridge", text);
        addDivider(info);
        addInfoRow(info, "版本", VERSION_LABEL + " · build 14", text);
        addDivider(info);
        addInfoRow(info, "包名", "org.oppobridge.diagnostic", text);
        addDivider(info);
        addInfoRow(info, "OPPO 健康作用域", "com.heytap.health", text);
        addDivider(info);
        addInfoRow(info, "OPPO 互联作用域", "com.oplus.linker", text);
        addDivider(info);
        addInfoRow(info, "主题", "跟随系统深浅色", text);
        content.addView(info);

        Button open = new Button(this);
        open.setText("打开 OPPO 健康");
        open.setTextSize(16);
        open.setTextColor(Color.WHITE);
        open.setTypeface(Typeface.DEFAULT_BOLD);
        open.setAllCaps(false);
        open.setBackground(rounded(accent, 18));
        open.setOnClickListener(v -> {
            try {
                Intent launch = getPackageManager().getLaunchIntentForPackage("com.heytap.health");
                if (launch != null) startActivity(launch);
            } catch (Throwable ignored) {
            }
        });
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52));
        op.topMargin = dp(20);
        content.addView(open, op);

        addSpace(20);
        LinearLayout about = card();
        about.addView(textView("关于 OPLink-Bridge", 16, text, true));
        TextView body = textView("独立的 ColorOS 实验项目，非 OPPO、Apple 或小米官方产品。Apple Watch 守护复用 OPPO 健康自己的连接路径；通知实验只调整 OPPO 互联的本机判断，不伪造通知、不绕过远端服务策略。\n\n原 MiLink Bridge 为 All Rights Reserved；本项目是参考公开行为的独立重写，采用 GPL-3.0-only，详见仓库 README 与 LICENSE。", 13, sub, false);
        body.setLineSpacing(0f, 1.25f);
        about.addView(body, margins(0, 10, 0, 0));
        content.addView(about);

        TextView foot = textView("OPLink-Bridge · 本地界面，无网络权限\n历史只保存元数据，不保存通知正文。", 12, sub, false);
        foot.setGravity(Gravity.CENTER);
        foot.setLineSpacing(0f, 1.25f);
        content.addView(foot, margins(0, 20, 0, 0));
    }

    private void confirmReset() {
        new AlertDialog.Builder(this)
                .setTitle("清空统计与事件记录？")
                .setMessage("将清除累计重试、累计放行次数和最近事件列表。不会改变功能开关、应用名单或 OPPO 系统设置。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清空", (dialog, which) -> {
                    try {
                        getContentResolver().call(BRIDGE, "reset_history", null, null);
                    } catch (Throwable ignored) {
                    }
                    renderCurrent(true);
                }).show();
    }

    // ------------------------------------------------------------------ hero + nav

    private void addHero(Snapshot s) {
        heroCard = new LinearLayout(this);
        heroCard.setOrientation(LinearLayout.VERTICAL);
        heroCard.setPadding(dp(22), dp(21), dp(22), dp(21));
        heroCard.setElevation(dp(5));
        TextView eyebrow = textView("APPLE WATCH  ·  OPPO 健康", 12, Color.argb(220, 255, 255, 255), true);
        heroCard.addView(eyebrow);
        heroStatus = textView("", 27, Color.WHITE, true);
        heroCard.addView(heroStatus, margins(0, 10, 0, 0));
        heroDetail = textView("", 13, Color.argb(225, 255, 255, 255), false);
        heroCard.addView(heroDetail, margins(0, 9, 0, 0));
        content.addView(heroCard);
        applyHero(s);
    }

    private void applyHero(Snapshot s) {
        if (heroCard == null || heroStatus == null) return;
        long age = s.updatedAt <= 0L ? Long.MAX_VALUE : System.currentTimeMillis() - s.updatedAt;
        String title;
        int start, end;
        if (age > 20000L) {
            title = "守护暂未上报";
            start = dark ? Color.rgb(75, 86, 103) : Color.rgb(112, 124, 142);
            end = dark ? Color.rgb(54, 64, 79) : Color.rgb(83, 94, 111);
            heroDetail.setText("请确认 LSPosed 作用域已启用，然后重新打开 OPPO 健康");
        } else if ("CONNECTED".equals(s.state)) {
            title = "Apple Watch 已连接";
            start = Color.rgb(17, 165, 125); end = Color.rgb(8, 120, 102);
            heroDetail.setText("状态稳定 · 最近变化 " + clock.format(new Date(s.stateChangedAt)) + " · 心跳 " + ago(age));
        } else if ("CONNECTING".equals(s.state)) {
            title = "正在连接 Apple Watch…";
            start = Color.rgb(245, 156, 41); end = Color.rgb(218, 112, 18);
            heroDetail.setText("OPPO 原生连接流程进行中 · 心跳 " + ago(age));
        } else if ("DISCONNECTED".equals(s.state)) {
            title = s.autoReconnect ? "已断开 · 自动重连接管" : "Apple Watch 已断开";
            start = Color.rgb(233, 88, 94); end = Color.rgb(181, 43, 62);
            heroDetail.setText("连续重试 " + s.attempts + " / " + WatchGuard.MAX_ATTEMPTS + " · 心跳 " + ago(age));
        } else {
            title = "等待 OPPO 健康上报";
            start = Color.rgb(96, 109, 130); end = Color.rgb(72, 84, 103);
            heroDetail.setText("模块已连接本地 Provider · 心跳 " + ago(age));
        }
        heroStatus.setText(title);
        heroDetail.setText(heroDetail.getText());
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{start, end});
        g.setCornerRadius(dp(26));
        heroCard.setBackground(g);
    }

    private void buildNav() {
        nav.removeAllViews();
        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int index = i;
            LinearLayout tab = new LinearLayout(this);
            tab.setOrientation(LinearLayout.VERTICAL);
            tab.setGravity(Gravity.CENTER);
            tab.setClickable(true);
            tab.setFocusable(true);
            tab.setPadding(dp(4), dp(5), dp(4), dp(4));
            if (i == currentTab) tab.setBackground(rounded(accentSoft, 20));
            TextView icon = textView(TAB_ICONS[i], 19, i == currentTab ? accent : sub, true);
            icon.setGravity(Gravity.CENTER);
            tab.addView(icon);
            TextView label = textView(TAB_NAMES[i], 11, i == currentTab ? accent : sub, i == currentTab);
            label.setGravity(Gravity.CENTER);
            tab.addView(label, margins(0, 1, 0, 0));
            tab.setOnClickListener(v -> {
                if (currentTab == index) {
                    renderCurrent(false);
                    return;
                }
                currentTab = index;
                renderCurrent(false);
            });
            nav.addView(tab, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        }
    }

    // ------------------------------------------------------------------ events

    private void addEvents(LinearLayout parent, List<Event> events) {
        for (int i = 0; i < events.size(); i++) {
            Event e = events.get(i);
            if (i > 0) addDivider(parent);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(2), dp(11), dp(2), dp(11));
            View dot = new View(this);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(eventColor(e));
            dot.setBackground(dotBg);
            row.addView(dot, new LinearLayout.LayoutParams(dp(8), dp(8)));
            LinearLayout texts = new LinearLayout(this);
            texts.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tlp.leftMargin = dp(11);
            row.addView(texts, tlp);
            TextView title = textView(e.label, 14, text, true);
            title.setMaxLines(1);
            title.setEllipsize(TextUtils.TruncateAt.END);
            texts.addView(title);
            if (!TextUtils.isEmpty(e.detail)) {
                TextView detail = textView(e.detail, 12, sub, false);
                detail.setMaxLines(2);
                detail.setEllipsize(TextUtils.TruncateAt.END);
                texts.addView(detail, margins(0, 3, 0, 0));
            }
            TextView when = textView(eventTime(e.time), 11, sub, false);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            wlp.leftMargin = dp(8);
            row.addView(when, wlp);
            parent.addView(row);
        }
    }

    private int eventColor(Event e) {
        String kind = e.kind == null ? "" : e.kind;
        if (kind.equals("connected")) return green;
        if (kind.equals("disconnected")) return red;
        if (kind.equals("retry")) return orange;
        if (kind.equals("connecting")) return accent;
        if (kind.startsWith("inbound_forced") || kind.startsWith("outbound_forced")) return accent;
        if (kind.startsWith("inbound_native") || kind.startsWith("outbound_native")) return green;
        if (kind.endsWith("_blocked")) return red;
        return sub;
    }

    private void emptyState(LinearLayout parent, String text) {
        TextView t = textView(text, 13, sub, false);
        t.setLineSpacing(0f, 1.25f);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(8), dp(16), dp(8), dp(16));
        parent.addView(t);
    }

    private String eventTime(long time) {
        Date d = new Date(time);
        Date now = new Date();
        boolean sameDay = new SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(d)
                .equals(new SimpleDateFormat("yyyyMMdd", Locale.getDefault()).format(now));
        return sameDay ? clock.format(d) : dateClock.format(d);
    }

    private List<Event> events(Snapshot s, String category, int limit) {
        List<Event> result = new ArrayList<>();
        for (int i = s.events.length() - 1; i >= 0 && result.size() < limit; i--) {
            JSONObject o = s.events.optJSONObject(i);
            if (o == null) continue;
            Event e = new Event();
            e.time = o.optLong("time", 0L);
            e.category = o.optString("category", "");
            e.kind = o.optString("kind", "");
            e.label = o.optString("label", "");
            e.detail = o.optString("detail", "");
            e.forced = o.optBoolean("forced", false);
            if ("notification".equals(category)) {
                if (!"in".equals(e.category) && !"out".equals(e.category)) continue;
            } else if (category != null && !category.equals(e.category)) continue;
            result.add(e);
        }
        return result;
    }

    // ------------------------------------------------------------------ actions

    private void setFlag(String method, boolean enabled) {
        try {
            Bundle request = new Bundle();
            request.putBoolean("enabled", enabled);
            getContentResolver().call(BRIDGE, method, null, request);
        } catch (Throwable ignored) {
        }
    }

    private void setAppRule(String direction, String key, boolean allowed) {
        try {
            Bundle request = new Bundle();
            request.putString("direction", direction);
            request.putString("key", key);
            request.putBoolean("allowed", allowed);
            getContentResolver().call(BRIDGE, "set_allow_app", null, request);
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------ generic view helpers

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(9), dp(18), dp(9));
        GradientDrawable g = rounded(surface, 24);
        g.setStroke(Math.max(1, dp(1)), divider);
        card.setBackground(g);
        card.setElevation(dp(1));
        return card;
    }

    private View switchRow(String title, String description, boolean checked,
                           android.widget.CompoundButton.OnCheckedChangeListener listener) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(1), dp(9), dp(1), dp(9));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = textView(title, 17, text, true);
        texts.addView(t);
        if (!TextUtils.isEmpty(description)) {
            TextView d = textView(description, 12, sub, false);
            d.setLineSpacing(0f, 1.18f);
            texts.addView(d, margins(0, 4, dp(12), 0));
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(checked);
        sw.setButtonTintList(ColorStateList.valueOf(accent));
        sw.setOnCheckedChangeListener(listener);
        row.addView(sw, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return row;
    }

    private void addInfoRow(LinearLayout parent, String label, String value, int valueColor) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(1), dp(13), dp(1), dp(13));
        TextView left = textView(label, 14, sub, false);
        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView right = textView(value, 14, valueColor, true);
        right.setGravity(Gravity.END);
        right.setMaxLines(3);
        right.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(right);
        parent.addView(row);
    }

    private void addDivider(LinearLayout parent) {
        View line = new View(this);
        line.setBackgroundColor(divider);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, dp(1)));
        p.leftMargin = dp(1); p.rightMargin = dp(1);
        parent.addView(line, p);
    }

    private void addLabel(String value) {
        TextView t = textView(value, 13, sub, true);
        t.setLetterSpacing(0.03f);
        content.addView(t, margins(4, 0, 4, 9));
    }

    private void addSpace(int dp) {
        content.addView(new Space(this), new LinearLayout.LayoutParams(1, dp(dp)));
    }

    private TextView textView(String value, float size, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private GradientDrawable rounded(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private LinearLayout.LayoutParams margins(int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.leftMargin = dp(left); p.topMargin = dp(top); p.rightMargin = dp(right); p.bottomMargin = dp(bottom);
        return p;
    }

    private LinearLayout.LayoutParams weighted(float weight, int left, int right) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight);
        p.leftMargin = dp(left); p.rightMargin = dp(right);
        return p;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private String ago(long millis) {
        long s = Math.max(0L, millis / 1000L);
        if (s < 2) return "刚刚";
        if (s < 60) return s + " 秒前";
        if (s < 3600) return (s / 60) + " 分钟前";
        return clock.format(new Date(System.currentTimeMillis() - millis));
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        handler.removeCallbacks(poller);
        handler.post(poller);
    }

    @Override
    protected void onPause() {
        resumed = false;
        handler.removeCallbacks(poller);
        super.onPause();
    }

    // ------------------------------------------------------------------ data classes

    private static final class Event {
        long time;
        String category, kind, label, detail;
        boolean forced;
    }

    private static final class Snapshot {
        String state = "UNKNOWN";
        String reason = "";
        long stateChangedAt, lastConnectedAt, updatedAt, retryDispatched;
        int attempts;
        boolean autoReconnect = true, inbound, outbound;
        boolean allowBoth, inboundOnly, outboundOnly;
        Set<String> inboundAllow = new HashSet<>(), outboundAllow = new HashSet<>();
        long totalRetries, totalInboundAllowed, totalOutboundAllowed, totalInboundForced, totalOutboundForced, totalRecoveries, totalDisconnects;
        long revision;
        JSONArray events = new JSONArray();

        static Snapshot from(Bundle b) {
            Snapshot s = new Snapshot();
            s.state = b.getString("state", "UNKNOWN");
            s.reason = b.getString("reason", "");
            s.stateChangedAt = b.getLong("state_changed_at", 0L);
            s.lastConnectedAt = b.getLong("last_connected_at", 0L);
            s.updatedAt = b.getLong("updated_at", 0L);
            s.retryDispatched = b.getLong("retry_dispatched", 0L);
            s.attempts = b.getInt("attempts", 0);
            s.autoReconnect = b.getBoolean("auto_reconnect", true);
            s.inbound = b.getBoolean("notification_unlock", false);
            s.outbound = b.getBoolean("outbound_unlock", false);
            s.allowBoth = b.getBoolean("allow_bidirectional", false);
            s.inboundOnly = b.getBoolean("inbound_allowlist_only", false);
            s.outboundOnly = b.getBoolean("outbound_allowlist_only", false);
            ArrayList<String> inAllow = b.getStringArrayList("inbound_allow");
            if (inAllow != null) s.inboundAllow.addAll(inAllow);
            ArrayList<String> outAllow = b.getStringArrayList("outbound_allow");
            if (outAllow != null) s.outboundAllow.addAll(outAllow);
            s.totalRetries = b.getLong("total_retries", 0L);
            s.totalInboundAllowed = b.getLong("total_inbound_allowed", 0L);
            s.totalOutboundAllowed = b.getLong("total_outbound_allowed", 0L);
            s.totalInboundForced = b.getLong("total_inbound_forced", 0L);
            s.totalOutboundForced = b.getLong("total_outbound_forced", 0L);
            s.totalRecoveries = b.getLong("total_recoveries", 0L);
            s.totalDisconnects = b.getLong("total_disconnects", 0L);
            s.revision = b.getLong("events_revision", 0L);
            try {
                s.events = new JSONArray(b.getString("events_json", "[]"));
            } catch (Throwable ignored) {
                s.events = new JSONArray();
            }
            return s;
        }
    }
}
