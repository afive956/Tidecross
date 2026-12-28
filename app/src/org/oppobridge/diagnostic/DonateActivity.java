package org.oppobridge.diagnostic;

import android.app.Activity;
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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** In-app page showing the author-provided WeChat and Alipay donation QR images. */
public final class DonateActivity extends Activity {
    private boolean dark;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dark = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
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
        column.setPadding(dp(20), dp(22), dp(20), dp(36));
        scroll.addView(column, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView title = textView("打赏作者", 26, text, true);
        column.addView(title);
        TextView intro = textView("感谢支持汐渡的独立开发。以下为作者提供的微信与支付宝收款码。", 13, sub, false);
        intro.setLineSpacing(0f, 1.25f);
        column.addView(intro, margins(0, 8, 0, 0));

        addQr(column, "微信 · 赞赏", "donate_wechat", surface, text);
        addQr(column, "支付宝 · 赞赏", "donate_alipay", surface, text);

        TextView note = textView("请截图后使用微信或支付宝的扫一扫/相册识别收款码；付款前请核对收款方。感谢你的支持。", 12, sub, false);
        note.setLineSpacing(0f, 1.25f);
        column.addView(note, margins(2, 14, 2, 0));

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
        backLp.topMargin = dp(18);
        column.addView(back, backLp);

        setContentView(scroll);
        applyImmersive();
    }

    private void addQr(LinearLayout parent, String label, String resourceName,
                       int surface, int text) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(surface);
        shape.setCornerRadius(dp(20));
        card.setBackground(shape);
        card.addView(textView(label, 17, text, true));
        ImageView image = new ImageView(this);
        image.setAdjustViewBounds(true);
        image.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int resId = getResources().getIdentifier(resourceName, "drawable", getPackageName());
        if (resId != 0) image.setImageResource(resId);
        LinearLayout.LayoutParams imageLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        imageLp.topMargin = dp(10);
        card.addView(image, imageLp);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.topMargin = dp(16);
        parent.addView(card, cardLp);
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
