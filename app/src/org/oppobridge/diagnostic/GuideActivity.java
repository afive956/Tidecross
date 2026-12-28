package org.oppobridge.diagnostic;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Friendly usage and background survival guides, written without developer jargon. */
public final class GuideActivity extends Activity {
    public static final String EXTRA_SECTION = "section";
    private boolean dark;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dark = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        String section = getIntent() == null ? null : getIntent().getStringExtra(EXTRA_SECTION);
        boolean keepAlive = "keepalive".equals(section);
        int bg = dark ? Color.rgb(10, 17, 28) : Color.rgb(243, 247, 252);
        int surface = dark ? Color.rgb(23, 34, 51) : Color.WHITE;
        int text = dark ? Color.rgb(238, 244, 250) : Color.rgb(22, 34, 48);
        int sub = dark ? Color.rgb(150, 169, 190) : Color.rgb(92, 108, 126);
        int accent = dark ? Color.rgb(86, 172, 255) : Color.rgb(19, 122, 219);
        Window window = getWindow();
        window.setStatusBarColor(bg);
        window.setNavigationBarColor(Color.TRANSPARENT);
        try {
            WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                int lightBars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(dark ? 0 : lightBars, lightBars);
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(WindowInsets.Type.navigationBars());
            }
        } catch (Throwable ignored) {
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(bg);
        scroll.setFillViewport(true);
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(20), dp(22), dp(20), dp(38));
        scroll.addView(column, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        column.addView(textView(keepAlive ? "保活教程" : "使用教程", 26, text, true));
        column.addView(textView(keepAlive
                        ? "让 OPPO 健康、OPPO 互联保持在后台，汐渡的守护和通知功能才不容易失效。"
                        : "按下面顺序设置，几分钟就能开始使用。遇到问题时先看「保活教程」。",
                13, sub, false), margins(0, 8, 0, 0));

        String[][] sections;
        if (keepAlive) {
            sections = new String[][]{
                    {"汐渡自己不需要常驻后台", "汐渡的守护和通知判断运行在「OPPO 健康」和「OPPO 互联」里。汐渡界面可以关掉，但不要让系统清掉这两个应用。"},
                    {"先检查连接", "保持 Apple Watch 与 OPPO 健康已连接，保持 iPhone 与 OPPO 互联已连接（OPPO 互联在部分系统里显示为「设备互联」）。不要强行停止这两个应用，也不要在最近任务里一键清理它们。"},
                    {"允许后台运行", "打开 设置 → 应用 → 应用管理 → 分别找到「OPPO 健康」和「OPPO 互联」→ 耗电管理/省电管理 → 允许后台活动，或关闭省电限制。页面里如果有「自启动」「关联启动」，也请允许。\n\n也可以回到汐渡的「设置」页，点「OPPO 健康应用信息」「OPPO 互联应用信息」直接进入。不同 ColorOS 版本的菜单名字可能不同，可以在设置顶部搜索「自启动」「省电管理」「后台运行」。"},
                    {"在最近任务里锁定", "打开多任务界面，把 OPPO 健康、OPPO 互联的卡片锁定（如果系统支持），避免一键清理或升级时被关掉。"},
                    {"LSPosed 要保持启用", "在 LSPosed 中保持汐渡启用，作用域保留「OPPO 健康」「OPPO 互联」。刚启用或修改作用域时，按 LSPosed 提示让这两个应用重新加载即可；不要用强行停止来刷新模块。"},
                    {"什么时候需要重新检查", "手机重启、更新 OPPO 健康或互联、开启超级省电，或清理过后台之后，如果发现通知/手表守护不工作，先检查上面的后台权限和 LSPosed 作用域，再打开一次 OPPO 健康看看连接。"},
                    {"尽量不要做", "不要把「强行停止」当作修复手段；不要清除 OPPO 健康或 OPPO 互联的数据。蓝牙、Apple Watch 与 iPhone 的连接状态由你正常管理，不需要为了保活反复重启手机。"}
            };
        } else {
            sections = new String[][]{
                    {"汐渡能做什么", "汐渡把手表连接和 iPhone ↔ OPPO 通知放在一个地方管理。短信、在 OPPO 上接听 iPhone 来电、通话录音由 OPPO 自带功能完成，不需要汐渡。"},
                    {"安装后先做三件事", "1）在 LSPosed 中启用汐渡。\n2）作用域勾选「OPPO 健康」和「OPPO 互联」（OPPO 互联在部分系统/LSPosed 列表中显示为「设备互联」）。\n3）打开一次汐渡，按提示允许通知。\n\n修改作用域后，按 LSPosed 的提示让这两个应用重新加载。"},
                    {"让手表断线后自动重连", "进入「手表」页，打开「断线后自动重连」。平时保持 OPPO 健康、蓝牙和 Apple Watch 的连接，不要强行停止 OPPO 健康。"},
                    {"接收 iPhone 通知", "在「通知」页打开「让 iPhone 通知显示在 OPPO 上」。如果某个 App 的通知还是不显示，先检查 iPhone 上 O+ 互联的通知权限，再打开下面的「只允许我勾选的应用」并勾选需要放行的 App。"},
                    {"把 OPPO 通知发到 iPhone", "在「通知」页打开「把本机通知发到 iPhone」。为了避免重复通知，打开这个开关会自动关闭上一个方向的开关。图片、进度、未接来电等通知不一定会转发，以 OPPO 和 iPhone 的规则为准。"},
                    {"手表恢复时显示“恢复中”", "在「通知」页找到「Apple Watch 恢复提示（可选）」，打开开关。需要时先按卡片里的按钮打开系统的「流体云显示实时活动」权限。只有手表真的断开并自动重连时才会显示，连上后自动消失，默认关闭。"},
                    {"保存通知文字（可选）", "在「通知」页找到「通知内容历史（可选）」。先授予「通知使用权」，再打开保存开关并确认。默认关闭；最多保存 80 条、7 天，会先遮住手机号、证件/银行卡号和验证码数字，只保存在本机，可随时关闭或清空。\n\n发出的通知只有在「把本机通知发到 iPhone」开启并且实际允许发送时才会保存。"},
                    {"看不到效果怎么办", "先打开汐渡「设置」页顶部的「运行检查」，看看手表守护上报、通知权限、恢复提示权限和通知使用权是否正常。再确认 LSPosed 中汐渡已启用、作用域包含两个应用，并检查「保活教程」里的后台权限。到 GitHub 仓库反馈问题时，可以用「查看环境信息」复制版本与状态，不要贴通知正文或个人信息。"}
            };
        }
        for (String[] item : sections) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(dp(16), dp(14), dp(16), dp(14));
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(surface);
            shape.setCornerRadius(dp(20));
            card.setBackground(shape);
            card.addView(textView(item[0], 17, text, true));
            TextView body = textView(item[1], 14, sub, false);
            body.setLineSpacing(0f, 1.28f);
            card.addView(body, margins(0, 7, 0, 0));
            column.addView(card, margins(0, 14, 0, 0));
        }

        Button back = new Button(this);
        back.setText("返回汐渡");
        back.setTextSize(15);
        back.setTextColor(Color.WHITE);
        back.setAllCaps(false);
        back.setTypeface(Typeface.DEFAULT_BOLD);
        back.setBackground(TideVisuals.accentButton(this,
                dark ? Color.rgb(35, 156, 235) : Color.rgb(19, 122, 219),
                dark ? Color.rgb(74, 112, 236) : Color.rgb(22, 87, 190), 18f));
        back.setOnClickListener(v -> finish());
        LinearLayout.LayoutParams backLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50));
        backLp.topMargin = dp(20);
        column.addView(back, backLp);
        setContentView(scroll);
        applyImmersive();
    }

    private void applyImmersive() {
        try {
            WindowInsetsController controller = getWindow().getInsetsController();
            if (controller != null) {
                controller.setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(WindowInsets.Type.navigationBars());
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) applyImmersive();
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
