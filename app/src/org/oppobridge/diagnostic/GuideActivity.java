package org.oppobridge.diagnostic;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Bilingual, compact usage / keep-alive guide using the same glass cards as the main UI. */
public final class GuideActivity extends Activity {
    public static final String EXTRA_SECTION = "section";
    private boolean dark;

    private static String L(String zh, String en) {
        return TideLang.pick(zh, en);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TideLang.init(this);
        dark = TideVisuals.resolveDark(this);
        String section = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_SECTION);
        boolean keepAlive = "keepalive".equals(section);
        int text = dark ? Color.rgb(238, 244, 250) : Color.rgb(22, 34, 48);
        int sub = dark ? Color.rgb(150, 169, 190) : Color.rgb(92, 108, 126);
        int accent = dark ? Color.rgb(86, 172, 255) : Color.rgb(19, 122, 219);
        TideVisuals.styleSystemBars(this, dark);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(18), dp(16), dp(18), dp(112));
        column.setBackgroundColor(dark ? Color.rgb(10, 17, 28) : Color.rgb(243, 247, 252));
        scroll.addView(column, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        scroll.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
            Insets gestures = insets.getInsets(WindowInsets.Type.systemGestures());
            column.setPadding(dp(18), bars.top + dp(16), dp(18),
                    Math.max(bars.bottom, gestures.bottom) + dp(24));
            return insets;
        });

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        TideVisuals.BrandMarkView mark = new TideVisuals.BrandMarkView(this, dark);
        header.addView(mark, new LinearLayout.LayoutParams(dp(44), dp(44)));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(textView(keepAlive ? L("保活指南", "Background guide") : L("使用指南", "Usage guide"), 24, text, true));
        titles.addView(textView(keepAlive
                        ? L("让 OPPO 健康与 OPPO 互联保持在后台，守护和通知才不容易失效。",
                        "Keep OPPO Health and OPPO Linker alive so the guard and notifications keep working.")
                        : L("按下面几步完成设置，遇到问题先看保活指南。", "A few steps to get started; check the background guide if something stops working."),
                12, sub, false), margins(0, 4, 0, 0));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tlp.leftMargin = dp(12);
        header.addView(titles, tlp);
        column.addView(header);
        column.addView(new android.widget.Space(this), new LinearLayout.LayoutParams(1, dp(12)));

        String[][] sections;
        if (keepAlive) {
            sections = new String[][]{
                    {L("说明", "How it works"), L("汐渡的 Hook 运行在「OPPO 健康」和「OPPO 互联」里；汐渡界面可以关掉，但不要强行停止这两个应用。",
                            "Tidecross hooks run inside OPPO Health and OPPO Linker. The Tidecross UI can be closed, but do not force-stop those two apps.")},
                    {L("允许后台运行", "Allow background activity"), L("设置 → 应用 → 应用管理 → OPPO 健康 / OPPO 互联 → 耗电管理/省电管理 → 允许后台活动，并允许自启动。不同 ColorOS 入口名称可能不同。",
                            "Settings → Apps → App management → OPPO Health / OPPO Linker → Battery → Allow background activity, and allow auto-start. Menu names differ across ColorOS versions.")},
                    {L("最近任务锁定", "Lock in Recents"), L("在多任务界面锁定这两张卡片（如果系统支持），避免一键清理时被关掉。",
                            "Lock both cards in Recents (if supported) so one-tap cleaning does not close them.")},
                    {L("LSPosed 保持启用", "Keep LSPosed scopes"), L("启用汐渡，作用域保留 OPPO 健康、OPPO 互联；来电保护还需勾选「电话」(com.android.incallui)。修改后按 LSPosed 提示让对应应用重新加载，不要用强行停止刷新模块。",
                            "Enable Tidecross for OPPO Health and OPPO Linker; call guard also needs Phone (com.android.incallui). After changing scopes, let LSPosed reload the apps; do not force-stop them to refresh the module.")},
                    {L("什么时候重新检查", "When to re-check"), L("重启、更新 OPPO 应用、超级省电或清理后台后若功能失效，先检查作用域和后台权限，再打开一次 OPPO 健康。",
                            "After a reboot, OPPO app update, Super Power Saving or background cleaning, re-check the scopes and background permissions, then open OPPO Health once.")},
                    {L("可选 Root 守护", "Optional root guard"), L("设置页「Root 守护」可开启：每分钟轻量检查 OPPO 健康/互联进程与状态更新，异常时用 root 重新拉起；不持有唤醒锁，也不常驻 Java 进程。首次开启需 root 授权，通话中会延后，不会重启手机、切换蓝牙或清除数据。",
                            "Settings → Root guard is optional: a light once-a-minute check of the OPPO Health/Linker process and its status freshness, restarting with root only when needed. No wake lock and no Java daemon. First use asks for root; actions defer during calls and never reboot, toggle Bluetooth or clear data.")},
                    {L("尽量不要做", "Avoid"), L("不要强行停止 OPPO 健康/互联，不要清除它们的数据；不需要为了保活反复重启手机。",
                            "Do not force-stop OPPO Health/Linker or clear their data; no need to reboot for keep-alive.")}
            };
        } else {
            sections = new String[][]{
                    {L("安装后先做三件事", "Install checklist"), L("1）在 LSPosed 中启用汐渡。\n2）作用域勾选「OPPO 健康」「OPPO 互联」；来电保护再勾「电话」(com.android.incallui)。\n3）打开一次汐渡并按提示允许通知。",
                            "1) Enable Tidecross in LSPosed.\n2) Scope: OPPO Health and OPPO Linker; add Phone (com.android.incallui) for call guard.\n3) Open Tidecross once and allow notifications.")},
                    {L("手表自动重连", "Watch auto-reconnect"), L("进入「手表」页打开「断线后自动重连」；不要强行停止 OPPO 健康。",
                            "Open Watch and turn on Auto-reconnect; do not force-stop OPPO Health.")},
                    {L("iPhone → OPPO 通知", "iPhone → OPPO alerts"), L("官方只提供常用应用 + 一个总开关，所以汐渡保留逐应用补充放行：通知页打开「放行 iPhone 通知」；不显示某应用时，先检查 iPhone 的通知权限，再开启「只放行我勾选的应用」并勾选它。",
                            "OPPO only offers common apps plus one master switch, so Tidecross keeps a per-app supplement: enable Allow iPhone notifications. If one app still does not show, check its permission on iPhone, then turn on Only selected apps and check it.")},
                    {L("OPPO → iPhone 通知", "OPPO → iPhone alerts"), L("完全使用 OPPO 互联官方的主开关与逐应用名单；汐渡不介入、不重复实现。",
                            "Fully controlled by OPPO Linker's native master switch and per-app list; Tidecross does not hook or duplicate it.")},
                    {L("iPhone 骚扰来电保护", "iPhone spam-call guard"), L("设置页打开后，命中 OPPO 电话已开启的骚扰拦截类型的 iPhone 来电会被自动挂断。需要「电话」作用域和系统号码识别；普通 SIM 来电仍由 OPPO 处理。",
                            "When enabled, iPhone calls matching OPPO Phone's enabled harassment categories are rejected. Requires the Phone scope and system caller ID; ordinary SIM calls stay with OPPO.")},
                    {L("通知内容历史（可选）", "Notification content history"), L("默认关闭。先授予通知使用权再开启；最多 300 条 / 30 天，敏感数字先遮挡，只保存在本机。展开后可按关键词和时间范围筛选，处理记录同样支持。",
                            "Off by default. Grant notification access first; up to 300 entries / 30 days, sensitive digits are masked and stay local. Expand the list to filter by keyword and time range; processing history works the same way.")},
                    {L("通知图标包（可选）", "Notification icon pack"), L("ZIP 内图片按 Bundle ID 命名（如 com.tencent.xin.png），只替换通知大图标；状态栏小图标仍由 OPPO 提供。",
                            "Name images in the ZIP by Bundle ID (for example com.tencent.xin.png). Only the notification large icon is replaced; the status-bar icon stays native.")},
                    {L("联网范围", "Network use"), L("只在你开启名称补全时发送缺少名称的 Bundle ID 到 Apple 公共接口，以及点按检查更新时访问 GitHub 官方 API；不发送通知文字、号码或账号。",
                            "Only missing Bundle IDs are sent to Apple's public lookup when name completion is on, plus GitHub's official API when you tap Check for updates; no notification text, numbers or accounts.")},
                    {L("看不到效果", "Nothing works"), L("先在设置页顶部看运行检查与 Hook 适配状态，再确认 LSPosed 作用域和后台权限；反馈时用「查看环境信息」复制版本与状态，不要贴通知正文或个人信息。",
                            "Check Run check and Hook compatibility in Settings, then confirm LSPosed scopes and background permissions. For feedback, copy Environment info; never post notification text or personal data.")}
            };
        }
        for (String[] item : sections) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(18), dp(14), dp(18), dp(15));
            card.setBackground(TideVisuals.glass(this, dark, 25f, 0));
            card.addView(textView(item[0], 16, text, true));
            TextView body = textView(item[1], 13, sub, false);
            body.setLineSpacing(0f, 1.26f);
            card.addView(body, margins(0, 6, 0, 0));
            column.addView(card, margins(0, 12, 0, 0));
        }

        Button back = new Button(this);
        back.setText(L("返回汐渡", "Back to Tidecross"));
        back.setTextSize(15);
        back.setTextColor(Color.WHITE);
        back.setAllCaps(false);
        back.setTypeface(Typeface.DEFAULT_BOLD);
        back.setBackground(TideVisuals.accentButton(this,
                dark ? Color.rgb(35, 156, 235) : Color.rgb(19, 122, 219),
                dark ? Color.rgb(74, 112, 236) : Color.rgb(22, 87, 190), 18f));
        back.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48));
        backLp.topMargin = dp(18);
        column.addView(back, backLp);
        setContentView(scroll);
        TideVisuals.flattenButtons(scroll);
        scroll.requestApplyInsets();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) TideVisuals.styleSystemBars(this, dark);
    }

    private TextView textView(String value, float size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        return view;
    }

    private LinearLayout.LayoutParams margins(int left, int top, int right, int bottom) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(left), dp(top), dp(right), dp(bottom));
        return lp;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
