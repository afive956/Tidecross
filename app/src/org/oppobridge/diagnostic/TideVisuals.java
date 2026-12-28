package org.oppobridge.diagnostic;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.Switch;

/**
 * Tideglass visuals for the Tidecross companion UI.
 *
 * These are original, dependency-free platform drawings. They do not call OPPO's non-public
 * SystemUI/UXDesign classes. The ambient backdrop uses Android's hardware RenderEffect, and
 * the activity can additionally request the platform cross-window backdrop blur.
 */
final class TideVisuals {
    static final String UI_PREFS = "tidecross_ui_prefs";
    static final String PREF_THEME = "theme_mode";
    static final String THEME_SYSTEM = "system";
    static final String THEME_LIGHT = "light";
    static final String THEME_DARK = "dark";

    private TideVisuals() {}

    static String themeMode(Context context) {
        return context.getSharedPreferences(UI_PREFS, Context.MODE_PRIVATE)
                .getString(PREF_THEME, THEME_SYSTEM);
    }

    /** Theme preference (system / light / dark) shared by the dashboard and the guide pages. */
    static boolean resolveDark(Context context) {
        String mode = themeMode(context);
        if (THEME_DARK.equals(mode)) return true;
        if (THEME_LIGHT.equals(mode)) return false;
        return (context.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    /**
     * Edge-to-edge system bars for a normal daily-use app: keep the gesture pill visible,
     * transparent navigation bar with no forced scrim, and let the system pick light or dark
     * bar icons from the app's own theme.
     */
    static void styleSystemBars(android.app.Activity activity, boolean dark) {
        try {
            android.view.Window window = activity.getWindow();
            window.setDecorFitsSystemWindows(false);
            window.setStatusBarColor(Color.TRANSPARENT);
            window.setNavigationBarColor(Color.TRANSPARENT);
            window.setNavigationBarDividerColor(Color.TRANSPARENT);
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
            android.view.WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                int lightBars = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
                        | android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
                controller.setSystemBarsAppearance(dark ? 0 : lightBars, lightBars);
            }
        } catch (Throwable ignored) {
        }
    }

    static float dp(Context context, float value) {
        return value * context.getResources().getDisplayMetrics().density;
    }

    static int alphaColor(int color, int alpha) {
        return Color.argb(Math.max(0, Math.min(255, alpha)), Color.red(color), Color.green(color), Color.blue(color));
    }

    static Drawable glass(Context context, boolean dark, float radiusDp, int tint) {
        return new GlassDrawable(context, dark, radiusDp, tint);
    }

    /** Clearer surface whose backdrop is refreshed from the content scrolling underneath it. */
    static GlassDrawable liveGlass(Context context, boolean dark, float radiusDp, float strength) {
        return new GlassDrawable(context, dark, radiusDp, 0, strength);
    }

    static Drawable hero(Context context, int start, int end) {
        return new HeroDrawable(context, start, end);
    }

    static GradientDrawable accentButton(Context context, int start, int end, float radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{start, end});
        g.setCornerRadius(dp(context, radiusDp));
        g.setStroke(Math.max(1, Math.round(dp(context, 1f))), Color.argb(96, 255, 255, 255));
        return g;
    }

    static void styleSwitch(Switch sw, boolean dark, int accent) {
        ColorStateList track = new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{accent, dark ? Color.argb(80, 255, 255, 255) : Color.argb(58, 20, 51, 78)});
        ColorStateList thumb = new ColorStateList(
                new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                new int[]{Color.WHITE, dark ? Color.rgb(225, 244, 255) : Color.WHITE});
        sw.setTrackTintList(track);
        sw.setThumbTintList(thumb);
    }

    /** Custom pill buttons should not carry the Material default elevation shadow. */
    static void flattenButtons(View root) {
        if (root == null) return;
        if (root instanceof android.widget.Button) {
            root.setStateListAnimator(null);
            root.setElevation(0f);
            root.setTranslationZ(0f);
        }
        if (root instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) root;
            for (int i = 0; i < group.getChildCount(); i++) {
                flattenButtons(group.getChildAt(i));
            }
        }
    }

    /** Translucent rounded surface with a bright rim, soft sheen and no bitmap capture. */
    static final class GlassDrawable extends Drawable {
        private final Context context;
        private final boolean dark;
        private final float radiusDp;
        private final int tint;
        private final float strength;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint depth = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint snapshotPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        private final RectF rect = new RectF();
        private final RectF rim = new RectF();
        private Bitmap snapshot;
        private BitmapShader snapshotShader;
        private float radiusPx, rimRadiusPx, strokeWidth;
        private int lastWidth = -1, lastHeight = -1;
        private int drawableAlpha = 255;

        GlassDrawable(Context context, boolean dark, float radiusDp, int tint) {
            this(context, dark, radiusDp, tint, 1f);
        }

        GlassDrawable(Context context, boolean dark, float radiusDp, int tint, float strength) {
            this.context = context;
            this.dark = dark;
            this.radiusDp = radiusDp;
            this.tint = tint;
            this.strength = strength;
            fill.setStyle(Paint.Style.FILL);
            sheen.setStyle(Paint.Style.FILL);
            depth.setStyle(Paint.Style.FILL);
            stroke.setStyle(Paint.Style.STROKE);
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            lastWidth = -1;
            lastHeight = -1;
            invalidateSelf();
        }

        private void rebuild() {
            Rect b = getBounds();
            if (b.isEmpty()) return;
            int w = b.width(), h = b.height();
            if (w == lastWidth && h == lastHeight) return;
            lastWidth = w;
            lastHeight = h;
            float inset = dp(context, 0.75f);
            rect.set(b.left + inset, b.top + inset, b.right - inset, b.bottom - inset);
            if (rect.width() <= 0 || rect.height() <= 0) return;
            radiusPx = Math.max(0f, dp(context, radiusDp) - inset);
            int[] colors;
            if (tint != 0) {
                int base = dark ? 70 : 44;
                colors = new int[]{
                        alphaColor(tint, base + (dark ? 28 : 22)),
                        alphaColor(tint, base),
                        alphaColor(tint, Math.max(12, base - (dark ? 20 : 12)))};
            } else if (dark) {
                colors = new int[]{Color.argb(scaled(51), 255, 255, 255), Color.argb(scaled(24), 232, 247, 255),
                        Color.argb(scaled(13), 180, 222, 255)};
            } else {
                colors = new int[]{Color.argb(scaled(192), 255, 255, 255), Color.argb(scaled(132), 255, 255, 255),
                        Color.argb(scaled(94), 245, 252, 255)};
            }
            fill.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                    colors, new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
            sheen.setShader(new RadialGradient(rect.left + rect.width() * 0.2f, rect.top,
                    Math.max(rect.width() * 0.9f, dp(context, 1f)),
                    new int[]{Color.argb(scaled(dark ? 34 : 84), 255, 255, 255), Color.argb(0, 255, 255, 255)},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            float rimStrength = 0.55f + 0.45f * Math.min(1f, strength);
            int high = alphaColor(Color.WHITE, Math.round((dark ? 108 : 205) * rimStrength));
            int low = dark ? alphaColor(Color.rgb(196, 235, 255), Math.round(22 * rimStrength))
                    : alphaColor(Color.WHITE, Math.round(56 * rimStrength));
            int middle = alphaColor(Color.WHITE, Math.round((dark ? 44 : 88) * rimStrength));
            strokeWidth = dp(context, 1.0f);
            stroke.setStrokeWidth(strokeWidth);
            rim.set(rect);
            rim.inset(strokeWidth / 2f, strokeWidth / 2f);
            rimRadiusPx = Math.max(0f, radiusPx - strokeWidth / 2f);
            stroke.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                    new int[]{high, middle, low}, new float[]{0f, 0.46f, 1f}, Shader.TileMode.CLAMP));
            depth.setShader(new LinearGradient(rect.left, rect.top, rect.left, rect.bottom,
                    new int[]{Color.argb(0, 8, 24, 42), Color.argb(0, 8, 24, 42),
                            Color.argb(scaled(dark ? 26 : 10), 8, 24, 42)},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
            if (snapshot != null && !snapshot.isRecycled()) {
                if (snapshotShader == null) {
                    snapshotShader = new BitmapShader(snapshot, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
                }
                Matrix matrix = new Matrix();
                matrix.setScale(rect.width() / snapshot.getWidth(), rect.height() / snapshot.getHeight());
                matrix.postTranslate(rect.left, rect.top);
                snapshotShader.setLocalMatrix(matrix);
                snapshotPaint.setShader(snapshotShader);
            } else {
                snapshotPaint.setShader(null);
            }
        }

        private int scaled(int alpha) {
            return Math.max(0, Math.min(255, Math.round(alpha * strength)));
        }

        @Override
        public void draw(Canvas canvas) {
            rebuild();
            if (rect.isEmpty()) return;
            if (snapshot != null && !snapshot.isRecycled() && snapshotPaint.getShader() != null) {
                snapshotPaint.setAlpha(drawableAlpha);
                canvas.drawRoundRect(rect, radiusPx, radiusPx, snapshotPaint);
            }
            fill.setAlpha(drawableAlpha);
            depth.setAlpha(drawableAlpha);
            sheen.setAlpha(drawableAlpha);
            stroke.setAlpha(drawableAlpha);
            canvas.drawRoundRect(rect, radiusPx, radiusPx, fill);
            canvas.drawRoundRect(rect, radiusPx, radiusPx, depth);
            canvas.drawRoundRect(rect, radiusPx, radiusPx, sheen);
            canvas.drawRoundRect(rim, rimRadiusPx, rimRadiusPx, stroke);
        }

        /** Owns the supplied low-resolution blurred snapshot; the previous one is recycled. */
        void setSnapshot(Bitmap next) {
            if (snapshot == next) return;
            if (snapshot != null && !snapshot.isRecycled()) snapshot.recycle();
            snapshot = next;
            snapshotShader = next == null ? null
                    : new BitmapShader(next, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            lastWidth = -1;
            lastHeight = -1;
            invalidateSelf();
        }

        void releaseSnapshot() {
            if (snapshot != null && !snapshot.isRecycled()) snapshot.recycle();
            snapshot = null;
            snapshotShader = null;
            lastWidth = -1;
            lastHeight = -1;
            invalidateSelf();
        }

        @Override
        public void getOutline(android.graphics.Outline outline) {
            outline.setRoundRect(getBounds(), dp(context, radiusDp));
        }

        @Override
        public void setAlpha(int alpha) {
            drawableAlpha = alpha;
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            fill.setColorFilter(colorFilter);
            sheen.setColorFilter(colorFilter);
            depth.setColorFilter(colorFilter);
            stroke.setColorFilter(colorFilter);
            snapshotPaint.setColorFilter(colorFilter);
            invalidateSelf();
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Saturated glass hero with a moving-tide curve motif. */
    static final class HeroDrawable extends Drawable {
        private static final float RADIUS_DP = 30f;
        private final Context context;
        private final int start, end;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint waves = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint sheen = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint mask = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final RectF rect = new RectF();
        private final RectF rim = new RectF();
        private float radiusPx, rimRadiusPx, strokeWidth;
        private int drawableAlpha = 255;
        private int lastWidth = -1, lastHeight = -1;

        HeroDrawable(Context context, int start, int end) {
            this.context = context;
            this.start = start;
            this.end = end;
            waves.setStyle(Paint.Style.STROKE);
            waves.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStyle(Paint.Style.STROKE);
            mask.setStyle(Paint.Style.FILL);
            mask.setColor(Color.BLACK);
            mask.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            lastWidth = -1;
            lastHeight = -1;
            invalidateSelf();
        }

        private void rebuild() {
            int w = getBounds().width(), h = getBounds().height();
            if (w <= 0 || h <= 0 || (w == lastWidth && h == lastHeight)) return;
            lastWidth = w;
            lastHeight = h;
            float inset = dp(context, 0.5f);
            rect.set(getBounds().left + inset, getBounds().top + inset,
                    getBounds().right - inset, getBounds().bottom - inset);
            if (rect.width() <= 0 || rect.height() <= 0) return;
            radiusPx = Math.max(0f, dp(context, RADIUS_DP) - inset);
            fill.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                    new int[]{start, end}, new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            glow.setShader(new RadialGradient(rect.left + w * 0.9f, rect.top + h * 0.05f, w * 0.8f,
                    new int[]{Color.argb(82, 255, 255, 255), Color.argb(0, 255, 255, 255)},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            sheen.setShader(new LinearGradient(rect.left, rect.top, rect.left + w * 0.45f, rect.top + h,
                    new int[]{Color.argb(57, 255, 255, 255), Color.argb(0, 255, 255, 255)},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            strokeWidth = dp(context, 1.1f);
            stroke.setStrokeWidth(strokeWidth);
            rim.set(rect);
            rim.inset(strokeWidth / 2f, strokeWidth / 2f);
            rimRadiusPx = Math.max(0f, radiusPx - strokeWidth / 2f);
            stroke.setShader(new LinearGradient(rect.left, rect.top, rect.right, rect.bottom,
                    new int[]{Color.argb(200, 255, 255, 255), Color.argb(68, 255, 255, 255),
                            Color.argb(35, 255, 255, 255)},
                    new float[]{0f, 0.4f, 1f}, Shader.TileMode.CLAMP));
        }

        @Override
        public void draw(Canvas canvas) {
            rebuild();
            if (rect.isEmpty()) return;
            fill.setAlpha(drawableAlpha);
            glow.setAlpha(drawableAlpha);
            sheen.setAlpha(drawableAlpha);
            canvas.drawRoundRect(rect, radiusPx, radiusPx, fill);
            canvas.drawRoundRect(rect, radiusPx, radiusPx, glow);
            canvas.drawRoundRect(rect, radiusPx, radiusPx, sheen);
            float w = rect.width(), h = rect.height();
            waves.setStrokeWidth(dp(context, 1.25f));
            // Draw the wave motif into a layer, then keep only the pixels inside the
            // anti-aliased rounded silhouette (clipPath is not anti-aliased on this canvas).
            int layer = canvas.saveLayer(rect, null);
            for (int i = 0; i < 4; i++) {
                float shift = i * dp(context, 14f);
                Path p = new Path();
                p.moveTo(rect.left + w * 0.47f - shift * 0.45f, rect.bottom + shift * 0.55f);
                p.cubicTo(rect.left + w * 0.62f - shift * 0.28f, rect.top + h * 0.75f,
                        rect.left + w * 0.76f - shift * 0.12f, rect.top + h * 0.55f - shift * 0.25f,
                        rect.right + shift * 0.2f, rect.top + h * 0.30f - shift * 0.62f);
                waves.setColor(Color.argb(66 - i * 12, 255, 255, 255));
                canvas.drawPath(p, waves);
            }
            mask.setAlpha(drawableAlpha);
            canvas.drawRoundRect(rect, radiusPx, radiusPx, mask);
            canvas.restoreToCount(layer);
            stroke.setAlpha(drawableAlpha);
            canvas.drawRoundRect(rim, rimRadiusPx, rimRadiusPx, stroke);
        }

        @Override
        public void getOutline(android.graphics.Outline outline) {
            outline.setRoundRect(getBounds(), dp(context, RADIUS_DP));
        }

        @Override
        public void setAlpha(int alpha) {
            drawableAlpha = alpha;
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {}

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /**
     * GPU-blurred ambient light. This is a real RenderEffect layer, not a screenshot of another
     * window. In translucent mode the activity window also asks ColorOS to blur what is behind it.
     */
    static final class Backdrop extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final boolean dark;
        private final boolean translucent;

        Backdrop(Context context, boolean dark, boolean translucent) {
            this(context, dark, translucent, true);
        }

        Backdrop(Context context, boolean dark, boolean translucent, boolean blur) {
            super(context);
            this.dark = dark;
            this.translucent = translucent;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            if (blur) {
                setRenderEffect(RenderEffect.createBlurEffect(dp(context, 38f), dp(context, 38f),
                        Shader.TileMode.CLAMP));
            }
        }

        private void blob(Canvas canvas, int width, int height, float cx, float cy, float radius, int color, int alpha) {
            paint.setShader(new RadialGradient(cx, cy, radius,
                    new int[]{alphaColor(color, alpha), alphaColor(color, Math.round(alpha * 0.55f)),
                            alphaColor(color, 0)},
                    new float[]{0f, 0.54f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, radius, paint);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            int a = translucent ? (dark ? 218 : 222) : 255;
            paint.setShader(new LinearGradient(0, 0, w * 0.32f, h,
                    new int[]{Color.argb(a, dark ? 5 : 233, dark ? 16 : 243, dark ? 30 : 252),
                            Color.argb(a, dark ? 11 : 242, dark ? 22 : 235, dark ? 43 : 252)},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawRect(0, 0, w, h, paint);
            if (dark) {
                blob(canvas, w, h, -w * 0.08f, h * 0.07f, w * 0.82f, 0x00D8C4, 138);
                blob(canvas, w, h, w * 1.03f, h * 0.17f, w * 0.88f, 0x246BFF, 168);
                blob(canvas, w, h, w * 0.09f, h * 0.62f, w * 0.78f, 0x7B4DEB, 120);
                blob(canvas, w, h, w * 0.94f, h * 0.75f, w * 0.8f, 0xED4D86, 94);
                blob(canvas, w, h, w * 0.46f, h * 1.04f, w * 0.78f, 0x0DB3D1, 82);
            } else {
                blob(canvas, w, h, -w * 0.11f, h * 0.04f, w * 0.82f, 0x39D9D1, 146);
                blob(canvas, w, h, w * 1.06f, h * 0.16f, w * 0.88f, 0x5C96FF, 148);
                blob(canvas, w, h, w * 0.06f, h * 0.61f, w * 0.78f, 0xA79AFF, 93);
                blob(canvas, w, h, w * 0.94f, h * 0.72f, w * 0.8f, 0xFFB38F, 131);
                blob(canvas, w, h, w * 0.48f, h * 1.04f, w * 0.78f, 0x4ADBC3, 83);
            }
        }
    }

    /** Original Tidecross mark: two luminous points joined by a fluid arc over a glass bead. */
    static final class BrandMarkView extends View {
        private final Paint disc = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.DITHER_FLAG);
        private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bead = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final boolean dark;

        BrandMarkView(Context context, boolean dark) {
            super(context);
            this.dark = dark;
            line.setStyle(Paint.Style.STROKE);
            line.setStrokeCap(Paint.Cap.ROUND);
            line.setStrokeJoin(Paint.Join.ROUND);
            glow.setStyle(Paint.Style.STROKE);
            glow.setStrokeCap(Paint.Cap.ROUND);
            rim.setStyle(Paint.Style.STROKE);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        private void orb(Canvas canvas, float x, float y, float r, int core) {
            bead.setShader(new RadialGradient(x, y, r,
                    new int[]{Color.WHITE, core, alphaColor(core, 40)},
                    new float[]{0f, 0.58f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(x, y, r, bead);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float s = Math.min(getWidth(), getHeight());
            if (s <= 0) return;
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            disc.setShader(new RadialGradient(cx - s * 0.08f, cy - s * 0.12f, s * 0.52f,
                    new int[]{dark ? Color.rgb(30, 71, 102) : Color.argb(242, 255, 255, 255),
                            dark ? Color.rgb(11, 35, 57) : Color.argb(205, 218, 248, 255)},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, s * 0.46f, disc);
            rim.setStrokeWidth(Math.max(1f, s * 0.018f));
            rim.setColor(dark ? Color.argb(128, 216, 247, 255) : Color.argb(180, 255, 255, 255));
            canvas.drawCircle(cx, cy, s * 0.452f, rim);

            Path back = new Path();
            back.moveTo(cx - s * 0.23f, cy + s * 0.19f);
            back.cubicTo(cx - s * 0.10f, cy + s * 0.02f, cx + s * 0.07f, cy + s * 0.30f,
                    cx + s * 0.248f, cy + s * 0.055f);
            glow.setStrokeWidth(s * 0.115f);
            glow.setColor(dark ? Color.argb(75, 90, 227, 247) : Color.argb(56, 56, 162, 246));
            canvas.drawPath(back, glow);
            line.setStrokeWidth(s * 0.048f);
            line.setColor(dark ? Color.argb(136, 224, 250, 255) : Color.argb(124, 255, 255, 255));
            canvas.drawPath(back, line);

            Path main = new Path();
            main.moveTo(cx - s * 0.248f, cy + s * 0.078f);
            main.cubicTo(cx - s * 0.13f, cy - s * 0.195f, cx + s * 0.02f, cy + s * 0.205f,
                    cx + s * 0.248f, cy - s * 0.075f);
            line.setStrokeWidth(s * 0.066f);
            line.setShader(new LinearGradient(cx - s * 0.25f, cy, cx + s * 0.25f, cy,
                    new int[]{dark ? Color.rgb(124, 246, 227) : Color.rgb(5, 165, 190),
                            dark ? Color.rgb(151, 198, 255) : Color.rgb(51, 92, 232)},
                    null, Shader.TileMode.CLAMP));
            canvas.drawPath(main, line);

            orb(canvas, cx - s * 0.246f, cy + s * 0.078f, s * 0.067f,
                    dark ? Color.rgb(104, 238, 222) : Color.rgb(16, 182, 205));
            orb(canvas, cx + s * 0.246f, cy - s * 0.075f, s * 0.061f,
                    dark ? Color.rgb(141, 183, 255) : Color.rgb(72, 103, 239));
        }
    }

    /** Four small line icons drawn on Canvas, used by the floating dock. */
    static final class GlyphView extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int type;
        private int color;

        GlyphView(Context context, int type, int color) {
            super(context);
            this.type = type;
            this.color = color;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setGlyphColor(int color) {
            this.color = color;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float s = Math.min(getWidth(), getHeight());
            if (s <= 0) return;
            float cx = getWidth() / 2f, cy = getHeight() / 2f;
            p.setColor(color);
            p.setStrokeWidth(Math.max(1f, s * 0.084f));
            p.setStyle(Paint.Style.STROKE);
            Path path = new Path();
            switch (type) {
                case 0: // overview: a still tidal orbit
                    canvas.drawCircle(cx, cy, s * 0.32f, p);
                    path.moveTo(cx - s * 0.205f, cy + s * 0.07f);
                    path.cubicTo(cx - s * 0.08f, cy - s * 0.11f, cx + s * 0.075f, cy + s * 0.23f,
                            cx + s * 0.205f, cy + s * 0.055f);
                    canvas.drawPath(path, p);
                    break;
                case 1: // watch outline with crown and hands
                    RectF body = new RectF(cx - s * 0.22f, cy - s * 0.26f, cx + s * 0.22f, cy + s * 0.26f);
                    canvas.drawRoundRect(body, s * 0.13f, s * 0.13f, p);
                    canvas.drawLine(cx - s * 0.10f, cy - s * 0.37f, cx + s * 0.10f, cy - s * 0.37f, p);
                    canvas.drawLine(cx - s * 0.10f, cy + s * 0.37f, cx + s * 0.10f, cy + s * 0.37f, p);
                    canvas.drawLine(cx, cy - s * 0.055f, cx, cy + s * 0.06f, p);
                    canvas.drawLine(cx, cy + s * 0.06f, cx + s * 0.085f, cy + s * 0.105f, p);
                    break;
                case 2: // iPhone outline with a top pill, matching the watch glyph weight
                    RectF phone = new RectF(cx - s * 0.20f, cy - s * 0.34f, cx + s * 0.20f, cy + s * 0.34f);
                    canvas.drawRoundRect(phone, s * 0.11f, s * 0.11f, p);
                    canvas.drawLine(cx - s * 0.055f, cy - s * 0.245f, cx + s * 0.055f, cy - s * 0.245f, p);
                    break;
                default: // settings: balanced sliders
                    for (int i = -1; i <= 1; i++) {
                        float y = cy + i * s * 0.22f;
                        canvas.drawLine(cx - s * 0.31f, y, cx + s * 0.31f, y, p);
                        p.setStyle(Paint.Style.FILL);
                        canvas.drawCircle(cx + (i == -1 ? -s * 0.14f : (i == 0 ? s * 0.12f : -s * 0.03f)), y,
                                s * 0.075f, p);
                        p.setStyle(Paint.Style.STROKE);
                    }
                    break;
            }
        }
    }
}
