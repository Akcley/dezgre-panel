package com.dezgre.mobile;

import android.animation.ValueAnimator;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;

final class DezgrePreloadView extends FrameLayout {
    static final int LIGHT_BG = Color.rgb(244, 244, 245);
    static final int DARK_BG = Color.rgb(11, 11, 12);

    /** La pantalla de carga sale con el mismo tema con que se dejó el panel en este celular. */
    static boolean dark(Context context) {
        if ("system".equals(choice(context))) return systemDark(context);
        return context.getSharedPreferences("dezgre_ui", Context.MODE_PRIVATE).getBoolean("panel_dark", false);
    }

    /** El tema del celular. */
    static boolean systemDark(Context context) {
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES;
    }

    /** "light", "dark" o "system": lo elegido en el panel; vacío si todavía no se eligió. */
    static String choice(Context context) {
        return context.getSharedPreferences("dezgre_ui", Context.MODE_PRIVATE).getString("theme_choice", "");
    }

    static void rememberChoice(Context context, String choice) {
        if (!"light".equals(choice) && !"dark".equals(choice) && !"system".equals(choice)) return;
        context.getSharedPreferences("dezgre_ui", Context.MODE_PRIVATE).edit().putString("theme_choice", choice).apply();
    }

    static void rememberDark(Context context, boolean dark) {
        context.getSharedPreferences("dezgre_ui", Context.MODE_PRIVATE).edit().putBoolean("panel_dark", dark).apply();
    }

    /** Primero logo y rueda; luego el esqueleto de la app. El reloj se comparte entre pantallas seguidas. */
    private static final long LOGO_MS = 600L, MINIMUM_MS = 1100L, SAME_ENTRY_MS = 15000L;
    private static long since, lastSeen;

    /** Al volver del segundo plano la entrada empieza de nuevo. */
    static void restart() { since = 0L; }

    /** Lo que falta para que la entrada se alcance a ver. */
    static long remaining() { return Math.max(0L, since + MINIMUM_MS - SystemClock.uptimeMillis()); }

    DezgrePreloadView(Context context) {
        super(context);
        boolean dark = dark(context);
        setBackgroundColor(dark ? DARK_BG : LIGHT_BG);
        setClickable(true);
        long now = SystemClock.uptimeMillis();
        if (since == 0L || now - lastSeen > SAME_ENTRY_MS) since = now;
        lastSeen = now;

        final ShimmerSkeleton skeleton = new ShimmerSkeleton(context);
        addView(skeleton, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        final LinearLayout brand = new LinearLayout(context);
        brand.setOrientation(LinearLayout.VERTICAL);
        brand.setGravity(Gravity.CENTER);
        ImageView logo = new ImageView(context);
        logo.setImageResource(R.drawable.ic_launcher);
        logo.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        brand.addView(logo, new LinearLayout.LayoutParams(dp(78), dp(78)));
        ProgressBar spinner = new ProgressBar(context);
        spinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(dark ? Color.WHITE : Color.rgb(10, 10, 10)));
        LinearLayout.LayoutParams spinnerParams = new LinearLayout.LayoutParams(dp(28), dp(28));
        spinnerParams.topMargin = dp(20);
        brand.addView(spinner, spinnerParams);
        addView(brand, new LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        ));

        long wait = since + LOGO_MS - now;
        if (wait <= 0L) {
            brand.setVisibility(GONE);
            return;
        }
        skeleton.setAlpha(0f);
        postDelayed(() -> {
            brand.animate().alpha(0f).setDuration(160L).withEndAction(() -> brand.setVisibility(GONE)).start();
            skeleton.animate().alpha(1f).setDuration(200L).start();
        }, wait);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static final class ShimmerSkeleton extends View {
        private final Paint basePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint shimmerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix shimmerMatrix = new Matrix();
        private final Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private ValueAnimator animator;
        private float shimmerProgress = -1f;
        private LinearGradient gradient;

        ShimmerSkeleton(Context context) {
            super(context);
            basePaint.setColor(dark(context) ? Color.rgb(30, 30, 33) : Color.rgb(232, 233, 236));
            setLayerType(LAYER_TYPE_HARDWARE, null);
            startAnimation();
        }

        private void startAnimation() {
            animator = ValueAnimator.ofFloat(-1f, 1f);
            animator.setDuration(1400L);
            animator.setRepeatCount(ValueAnimator.INFINITE);
            animator.setInterpolator(new LinearInterpolator());
            animator.addUpdateListener(animation -> {
                shimmerProgress = (float) animation.getAnimatedValue();
                invalidate();
            });
            animator.start();
        }

        @Override
        protected void onSizeChanged(int w, int h, int oldw, int oldh) {
            super.onSizeChanged(w, h, oldw, oldh);
            gradient = new LinearGradient(
                    0, 0, Math.max(1, w / 2f), 0,
                    new int[]{
                            Color.argb(0, 255, 255, 255),
                            Color.argb(dark(getContext()) ? 22 : 120, 255, 255, 255),
                            Color.argb(0, 255, 255, 255)
                    },
                    new float[]{0f, 0.5f, 1f},
                    Shader.TileMode.CLAMP
            );
            shimmerPaint.setShader(gradient);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            boolean dark = dark(getContext());
            int width = getWidth(), height = getHeight(), side = dp(16), right = width - side;
            int half = (right - side - dp(10)) / 2;
            cardPaint.setColor(dark ? Color.rgb(23, 23, 26) : Color.WHITE);

            oval(canvas, side, dp(14), dp(44));
            oval(canvas, right - dp(44), dp(14), dp(44));
            oval(canvas, right - dp(98), dp(14), dp(44));
            block(canvas, side + dp(56), dp(20), dp(60), dp(10));
            block(canvas, side + dp(56), dp(38), dp(104), dp(16));

            card(canvas, side, dp(74), right - side, dp(98));
            block(canvas, side + dp(14), dp(90), dp(110), dp(11));
            block(canvas, side + dp(14), dp(114), dp(190), dp(32));
            for (int column = 0; column < 2; column++) {
                int left = side + column * (half + dp(10));
                card(canvas, left, dp(182), half, dp(80));
                block(canvas, left + dp(14), dp(196), dp(64), dp(10));
                block(canvas, left + dp(14), dp(218), dp(88), dp(26));
            }
            card(canvas, side, dp(272), right - side, dp(150));
            block(canvas, side + dp(14), dp(286), right - side - dp(28), dp(122));
            for (int top = dp(432); top + dp(68) < height - dp(84); top += dp(78)) {
                card(canvas, side, top, right - side, dp(68));
                block(canvas, side + dp(12), top + dp(12), dp(44), dp(44));
                block(canvas, side + dp(68), top + dp(20), dp(150), dp(11));
                block(canvas, side + dp(68), top + dp(40), dp(96), dp(9));
            }
            cardPaint.setColor(Color.rgb(13, 13, 15));
            canvas.drawRoundRect(dp(10), height - dp(72), width - dp(10), height - dp(10), dp(31), dp(31), cardPaint);
        }

        private void card(Canvas canvas, int left, int top, int width, int height) {
            canvas.drawRoundRect(left, top, left + width, top + height, dp(20), dp(20), cardPaint);
        }

        private void oval(Canvas canvas, int left, int top, int size) {
            canvas.drawOval(left, top, left + size, top + size, cardPaint);
        }

        private void block(Canvas canvas, int left, int top, int width, int height) {
            float radius = Math.min(dp(12), height / 2f);
            canvas.drawRoundRect(left, top, left + width, top + height, radius, radius, basePaint);
            if (gradient != null) {
                shimmerMatrix.setTranslate(shimmerProgress * getWidth() * 1.65f, 0f);
                gradient.setLocalMatrix(shimmerMatrix);
                canvas.drawRoundRect(left, top, left + width, top + height, radius, radius, shimmerPaint);
            }
        }

        private int dp(int value) {
            return Math.round(value * getResources().getDisplayMetrics().density);
        }

        @Override
        protected void onDetachedFromWindow() {
            if (animator != null) {
                animator.cancel();
                animator = null;
            }
            super.onDetachedFromWindow();
        }
    }
}
