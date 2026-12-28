package org.oppobridge.diagnostic;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Local status/settings UI for the OPPO Health Apple Watch guard prototype. */
public final class DiagnosticActivity extends Activity {
    private static final Uri BRIDGE = Uri.parse("content://" + BridgeProvider.AUTHORITY);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
    private TextView statusView;
    private TextView detailView;
    private TextView statsView;
    private Switch autoSwitch;
    private Switch unlockSwitch;
    private Switch outboundSwitch;
    private boolean updatingSwitch = false;
    private boolean updatingUnlockSwitch = false;
    private boolean updatingOutboundSwitch = false;
    private boolean resumed = false;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (!resumed) return;
            refresh();
            handler.postDelayed(this, 1000L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.rgb(247, 248, 250));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(28), dp(22), dp(32));
        scroll.addView(root);

        TextView title = new TextView(this);
        title.setText("OPPO Watch Bridge");
        title.setTextSize(28);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(Color.rgb(22, 24, 28));
        root.addView(title);

        TextView subtitle = new TextView(this);
        subtitle.setText("Apple Watch / 跨设备通知守护 · v0.5 实验原型");
        subtitle.setTextSize(15);
        subtitle.setTextColor(Color.rgb(100, 106, 116));
        root.addView(subtitle, topMargin(6));

        statusView = new TextView(this);
        statusView.setTextSize(21);
        statusView.setTypeface(Typeface.DEFAULT_BOLD);
        statusView.setTextColor(Color.WHITE);
        statusView.setGravity(Gravity.CENTER_VERTICAL);
        statusView.setPadding(dp(18), dp(18), dp(18), dp(18));
        root.addView(statusView, topMargin(24));

        detailView = new TextView(this);
        detailView.setTextSize(14);
        detailView.setTextColor(Color.rgb(68, 74, 84));
        detailView.setLineSpacing(0f, 1.15f);
        root.addView(detailView, topMargin(10));

        statsView = new TextView(this);
        statsView.setTextSize(14);
        statsView.setTextColor(Color.rgb(68, 74, 84));
        statsView.setLineSpacing(0f, 1.2f);
        root.addView(statsView, topMargin(14));

        autoSwitch = new Switch(this);
        autoSwitch.setText("断线后自动调用 OPPO 原生重连");
        autoSwitch.setTextSize(17);
        autoSwitch.setPadding(0, dp(16), 0, dp(16));
        autoSwitch.setOnCheckedChangeListener((buttonView, checked) -> {
            if (updatingSwitch) return;
            try {
                Bundle request = new Bundle();
                request.putBoolean("enabled", checked);
                getContentResolver().call(BRIDGE, "set_auto_reconnect", null, request);
            } catch (Throwable error) {
                detailView.setText("写入设置失败：" + error.getClass().getSimpleName());
            }
            refresh();
        });
        root.addView(autoSwitch, topMargin(18));

        unlockSwitch = new Switch(this);
        unlockSwitch.setText("实验：放行所有 iPhone→OPPO 通知");
        unlockSwitch.setTextSize(17);
        unlockSwitch.setPadding(0, dp(10), 0, dp(10));
        unlockSwitch.setOnCheckedChangeListener((buttonView, checked) -> {
            if (updatingUnlockSwitch) return;
            try {
                Bundle request = new Bundle();
                request.putBoolean("enabled", checked);
                getContentResolver().call(BRIDGE, "set_notification_unlock", null, request);
            } catch (Throwable error) {
                detailView.setText("写入通知设置失败：" + error.getClass().getSimpleName());
            }
            refresh();
        });
        root.addView(unlockSwitch);

        outboundSwitch = new Switch(this);
        outboundSwitch.setText("实验：放行所有 OPPO→iPhone 通知");
        outboundSwitch.setTextSize(17);
        outboundSwitch.setPadding(0, dp(10), 0, dp(10));
        outboundSwitch.setOnCheckedChangeListener((buttonView, checked) -> {
            if (updatingOutboundSwitch) return;
            try {
                Bundle request = new Bundle();
                request.putBoolean("enabled", checked);
                getContentResolver().call(BRIDGE, "set_outbound_unlock", null, request);
            } catch (Throwable error) {
                detailView.setText("写入反向通知设置失败：" + error.getClass().getSimpleName());
            }
            refresh();
        });
        root.addView(outboundSwitch);

        TextView note = new TextView(this);
        note.setText("这个开关只决定“是否在掉线后请求 OPPO 健康自己重连”，不会直接关闭 Apple Watch 连接。\n\n"
                + "工作方式\n"
                + "• 只在 OPPO 健康 :transport 进程中观察它自己的 Apple Watch 连接回调。\n"
                + "• 掉线后先等 5 秒，让 OPPO 自己的恢复逻辑有机会完成；未恢复时再调用 OPPO 自己的原生连接入口。\n"
                + "• 重试间隔逐步变长，最多 8 次；连接成功后计数清零。\n"
                + "• 不轮询 dumpsys、不修改蓝牙开关、不强停或重启任何应用、不重启手机。\n\n"
                + "注意\n"
                + "iPhone→OPPO 通知实验（默认关闭）\n"
                + "OPPO 互联会在收到 iPhone 的 ANCS 通知后，按总开关和每个应用开关决定是否展示。打开上面的通知开关后，模块只把这些本地放行判断改为允许；仍需要 ANCS 链接正常，并勾选 com.oplus.linker 作用域。它不会伪造通知或绕过 iPhone 端未发送的数据。该方向已用 Duolingo 的一条原本被拦截通知实机验证；其他应用与版本未逐一验证。\n\n"
                + "OPPO→iPhone 通知实验（默认关闭）\n"
                + "OPPO 互联在把本机通知发往 iPhone 前，还会检查“来自远端通知”总开关和本机应用的本地名单（实际手机上 63 个中仅 6 个开启）。打开这个反向开关后，模块只强制这两处本机判断，让通知继续交给 OPPO 自己的 iPhone 连接代理。它不保证 iPhone 端接受或展示，也不绕过可能存在的 iPhone/云端校验；通知内容、图标和可回复能力仍由 OPPO 原生逻辑处理。该方向尚未完成端到端验证。\n"
                + "为防止通知回环，当前原型将两个通知实验设为互斥：开启一个会自动关闭另一个。\n\n"
                + "这是连接守护原型，不是完整移植版。取消配对或停用 Apple Watch 前请先关闭自动重连，避免模块把有意的断开当作掉线。关闭“启用模块”或撤销对应作用域也会停止功能。\n\n"
                + "状态由 OPPO 健康内的模块每 5 秒上报；若长时间显示“等待上报”，请确认 LSPosed 中模块与作用域已开启，并重新打开 OPPO 健康。");
        note.setTextSize(14);
        note.setTextColor(Color.rgb(92, 98, 108));
        note.setLineSpacing(0f, 1.2f);
        root.addView(note, topMargin(16));

        Button open = new Button(this);
        open.setText("打开 OPPO 健康");
        open.setOnClickListener(v -> {
            try {
                Intent launch = getPackageManager().getLaunchIntentForPackage("com.heytap.health");
                if (launch != null) startActivity(launch);
            } catch (Throwable ignored) {
            }
        });
        root.addView(open, topMargin(18));

        setContentView(scroll);
        refresh();
    }

    private LinearLayout.LayoutParams topMargin(int dp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.topMargin = dp(dp);
        return p;
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        handler.removeCallbacks(poll);
        handler.post(poll);
    }

    @Override
    protected void onPause() {
        resumed = false;
        handler.removeCallbacks(poll);
        super.onPause();
    }

    private void refresh() {
        Bundle s = null;
        try {
            s = getContentResolver().call(BRIDGE, "get_snapshot", null, null);
        } catch (Throwable error) {
            detailView.setText("无法读取守护状态：" + error.getClass().getSimpleName() + ": " + error.getMessage());
            paintStatus("状态未知", Color.rgb(99, 105, 115));
            return;
        }
        if (s == null) return;
        String state = s.getString("state", "UNKNOWN");
        String reason = s.getString("reason", "");
        long updated = s.getLong("updated_at", 0L);
        long changed = s.getLong("state_changed_at", 0L);
        long connected = s.getLong("last_connected_at", 0L);
        long retryDispatched = s.getLong("retry_dispatched", 0L);
        int attempts = s.getInt("attempts", 0);
        boolean enabled = s.getBoolean("auto_reconnect", true);
        boolean unlock = s.getBoolean("notification_unlock", false);
        long age = updated <= 0 ? Long.MAX_VALUE : System.currentTimeMillis() - updated;

        if (updated <= 0 || age > 20000L) {
            paintStatus("等待 OPPO 健康上报", Color.rgb(99, 105, 115));
            detailView.setText("尚未收到守护心跳。\n请确认 LSPosed 中模块及 OPPO 健康作用域均已启用，然后重新打开 OPPO 健康。");
            statsView.setText("自动重连设置：" + (enabled ? "开" : "关"));
        } else {
            String label;
            int color;
            if ("CONNECTED".equals(state)) {
                label = "Apple Watch 已连接";
                color = Color.rgb(18, 138, 82);
            } else if ("CONNECTING".equals(state)) {
                label = "正在连接 Apple Watch…";
                color = Color.rgb(210, 122, 20);
            } else if ("DISCONNECTED".equals(state)) {
                label = enabled ? (attempts >= WatchGuard.MAX_ATTEMPTS ? "已断开 · 自动重试已暂停" : "已断开 · 后台自动重连接管") : "已断开 · 自动重连已关闭";
                color = enabled ? Color.rgb(197, 54, 54) : Color.rgb(99, 105, 115);
            } else {
                label = "等待连接事件";
                color = Color.rgb(99, 105, 115);
            }
            paintStatus(label, color);
            detailView.setText("内部状态：" + state + "（" + friendlyReason(reason) + "）\n"
                    + "状态变化：" + time(changed) + "\n"
                    + "最近心跳：" + time(updated) + "（" + Math.max(0, age / 1000) + " 秒前）");
            statsView.setText("自动重连设置：" + (enabled ? "开" : "关") + "\n"
                    + "当前连续重试计数：" + attempts + " / " + WatchGuard.MAX_ATTEMPTS + "\n"
                    + "已由守护调用 OPPO 原生重连：" + retryDispatched + " 次\n"
                    + "最近连接成功：" + (connected <= 0 ? "—" : time(connected)));
        }
        updatingSwitch = true;
        autoSwitch.setChecked(enabled);
        updatingSwitch = false;
        updatingUnlockSwitch = true;
        unlockSwitch.setChecked(unlock);
        updatingUnlockSwitch = false;
    }

    private void paintStatus(String text, int color) {
        statusView.setText(text);
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(18));
        statusView.setBackground(background);
    }

    private String friendlyReason(String reason) {
        if (reason == null || reason.isEmpty()) return "无";
        if (reason.startsWith("peer_disconnected")) return "系统连接回调报告断开";
        if (reason.equals("panta_failure:Throwable") || reason.startsWith("panta_failure")) return "OPPO 原生连接请求失败";
        if (reason.equals("panta_connection_initiated")) return "OPPO 已发起连接";
        if (reason.equals("panta_connection_success")) return "OPPO 原生连接回调成功";
        if (reason.equals("link_service_peer_connected")) return "系统连接回调报告已连接";
        if (reason.startsWith("guard_native_retry")) return "守护请求 OPPO 原生重连";
        if (reason.equals("request_timeout")) return "等待连接结果超时";
        if (reason.equals("pairing_rejected_no_retry")) return "配对被拒绝，不自动重试";
        if (reason.startsWith("OppoWatchBridge")) return "守护请求 OPPO 原生重连";
        return reason.length() > 36 ? reason.substring(0, 36) + "…" : reason;
    }

    private String time(long millis) {
        return millis <= 0 ? "—" : clock.format(new Date(millis));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
