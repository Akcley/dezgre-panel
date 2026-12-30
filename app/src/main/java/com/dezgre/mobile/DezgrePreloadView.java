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

import org.json.JSONArray;
import org.json.JSONObject;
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

    static void rememberLayout(Context context, String layout) {
        if (layout == null || layout.length() > 20000) return;
        context.getSharedPreferences("dezgre_ui", Context.MODE_PRIVATE).edit().putString("home_layout", layout).apply();
    }

    static void rememberDark(Context context, boolean dark) {
        context.getSharedPreferences("dezgre_ui", Context.MODE_PRIVATE).edit().putBoolean("panel_dark", dark).apply();
    }

    /** Primero logo y rueda; luego el esqueleto de la app. El reloj se comparte entre pantallas seguidas. */
    private static final long LOGO_MS = 600L, MINIMUM_MS = 1100L, SAME_ENTRY_MS = 15000L;
    private static long since, lastSeen;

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
            loadSaved();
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
            if (drawSaved(canvas)) return;
            boolean dark = dark(getContext());
            int width = getWidth(), height = getHeight();
            int side = dp(16), right = width - side, inner = side + dp(18), innerRight = right - dp(18);
            int third = (innerRight - inner) / 3;
            Paint white = fill(dark ? Color.rgb(23, 23, 26) : Color.WHITE);
            Paint darkCard = fill(dark ? Color.rgb(30, 30, 34) : Color.rgb(16, 16, 18));
            Paint onDark = fill(Color.rgb(64, 64, 70));
            Paint pill = fill(dark ? Color.rgb(30, 30, 34) : Color.WHITE);

            // Cabecera: avatar, saludo, nombre y dos botones redondos.
            oval(canvas, side, dp(62), dp(44), white);
            block(canvas, side + dp(56), dp(70), dp(118), dp(9), basePaint);
            block(canvas, side + dp(56), dp(88), dp(92), dp(16), basePaint);
            oval(canvas, right - dp(94), dp(62), dp(44), fill(dark ? Color.rgb(40, 40, 44) : Color.rgb(16, 16, 18)));
            oval(canvas, right - dp(44), dp(62), dp(44), white);

            // Tarjeta oscura: ventas del día, meta y barra.
            roundCard(canvas, side, dp(121), right, dp(339), dp(28), darkCard);
            block(canvas, inner, dp(142), dp(120), dp(11), onDark);
            block(canvas, inner, dp(164), dp(188), dp(10), onDark);
            block(canvas, inner, dp(196), dp(240), dp(30), onDark);
            block(canvas, inner, dp(236), dp(180), dp(10), onDark);
            block(canvas, inner, dp(282), dp(110), dp(10), onDark);
            block(canvas, innerRight - dp(44), dp(276), dp(44), dp(22), onDark);
            block(canvas, inner, dp(300), innerRight - inner, dp(10), onDark);
            block(canvas, inner, dp(318), dp(120), dp(9), onDark);

            // Tarjeta blanca: ventas del mes, segmentos y leyenda.
            roundCard(canvas, side, dp(354), right, dp(611), dp(28), white);
            block(canvas, inner, dp(372), dp(130), dp(16), basePaint);
            block(canvas, innerRight - dp(72), dp(370), dp(72), dp(28), pill);
            block(canvas, inner, dp(400), dp(230), dp(30), basePaint);
            block(canvas, inner, dp(440), dp(120), dp(9), basePaint);
            block(canvas, innerRight - dp(32), dp(440), dp(32), dp(9), basePaint);
            block(canvas, inner, dp(466), innerRight - inner, dp(24), basePaint);
            for (int row = 0; row < 2; row++) {
                for (int col = 0; col < 3; col++) {
                    int left = inner + col * third, top = dp(502) + row * dp(38);
                    oval(canvas, left, top + dp(2), dp(8), basePaint);
                    block(canvas, left + dp(14), top, dp(58), dp(9), basePaint);
                    block(canvas, left, top + dp(18), dp(34), dp(14), basePaint);
                }
            }

            // Expandir, Herramientas y sus cuadros.
            roundCard(canvas, side, dp(628), right, dp(670), dp(22), white);
            block(canvas, width / 2 - dp(45), dp(644), dp(90), dp(12), basePaint);
            block(canvas, side, dp(698), dp(120), dp(18), basePaint);
            roundCard(canvas, right - dp(104), dp(692), right, dp(728), dp(18), pill);
            block(canvas, right - dp(84), dp(704), dp(64), dp(12), basePaint);
            for (int row = 0; row < 2; row++) {
                for (int column = 0; column < 2; column++) {
                    int left = side + column * ((right - side - dp(10)) / 2 + dp(10));
                    int widthCard = (right - side - dp(10)) / 2;
                    int top = dp(740) + row * dp(92);
                    roundCard(canvas, left, top, left + widthCard, top + dp(82), dp(20), white);
                    block(canvas, left + dp(12), top + dp(18), dp(44), dp(44), basePaint);
                    block(canvas, left + dp(68), top + dp(26), dp(90), dp(11), basePaint);
                    block(canvas, left + dp(68), top + dp(46), dp(60), dp(9), basePaint);
                }
            }

            // Barra de abajo: cinco opciones, la primera seleccionada.
            roundCard(canvas, dp(10), height - dp(72), width - dp(10), height - dp(12), dp(30), fill(Color.rgb(13, 13, 15)));
            int navWidth = (width - dp(20)) / 5;
            for (int item = 0; item < 5; item++) {
                int center = dp(10) + navWidth * item + navWidth / 2;
                if (item == 0) roundCard(canvas, center - dp(34), height - dp(64), center + dp(34), height - dp(20), dp(22), fill(Color.WHITE));
                block(canvas, center - dp(12), height - dp(56), dp(24), dp(24), fill(item == 0 ? Color.rgb(13, 13, 15) : Color.rgb(70, 70, 76)));
            }
        }

        private JSONArray boxes;
        private double layoutWidth;
        private final Paint boxPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private void loadSaved() {
            try {
                JSONObject saved = new JSONObject(getContext()
                        .getSharedPreferences("dezgre_ui", Context.MODE_PRIVATE).getString("home_layout", ""));
                layoutWidth = saved.getDouble("width");
                boxes = saved.getJSONArray("boxes");
            } catch (Exception none) {
                boxes = null;
            }
        }

        /** El esqueleto con las medidas reales de la última pantalla de Inicio de este celular. */
        private boolean drawSaved(Canvas canvas) {
            if (boxes == null || layoutWidth < 200) return false;
            float scale = (float) (getWidth() / layoutWidth);
            for (int index = 0; index < boxes.length(); index++) {
                JSONArray box = boxes.optJSONArray(index);
                if (box == null || box.length() < 9) continue;
                float left = box.optInt(0) * scale, top = box.optInt(1) * scale;
                float right = left + box.optInt(2) * scale, bottom = top + box.optInt(3) * scale;
                float radius = box.optInt(4) * scale;
                boxPaint.setColor(Color.argb(box.optInt(8), box.optInt(5), box.optInt(6), box.optInt(7)));
                canvas.drawRoundRect(left, top, right, bottom, radius, radius, boxPaint);
                if (gradient != null && box.optInt(8) < 100) {
                    shimmerMatrix.setTranslate(shimmerProgress * getWidth() * 1.65f, 0f);
                    gradient.setLocalMatrix(shimmerMatrix);
                    canvas.drawRoundRect(left, top, right, bottom, radius, radius, shimmerPaint);
                }
            }
            return true;
        }

        private Paint fill(int color) {
            Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
            paint.setColor(color);
            return paint;
        }

        private void roundCard(Canvas canvas, int left, int top, int right, int bottom, int radius, Paint paint) {
            canvas.drawRoundRect(left, top, right, bottom, radius, radius, paint);
        }

        private void oval(Canvas canvas, int left, int top, int size, Paint paint) {
            canvas.drawOval(left, top, left + size, top + size, paint);
        }

        private void block(Canvas canvas, int left, int top, int width, int height, Paint paint) {
            float radius = Math.min(dp(12), height / 2f);
            canvas.drawRoundRect(left, top, left + width, top + height, radius, radius, paint);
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
