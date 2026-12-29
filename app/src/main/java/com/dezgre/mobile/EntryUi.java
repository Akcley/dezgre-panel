package com.dezgre.mobile;

import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.TextView;

/** Piezas comunes de las pantallas de ingreso y de tiendas: blanco y negro, como la app. */
final class EntryUi {
    static final int INK = Color.rgb(11, 11, 12);
    static final int WHITE = Color.WHITE;
    static final int FIELD = Color.rgb(244, 244, 245);
    static final int LINE = Color.rgb(228, 228, 231);
    static final int MUTED = Color.rgb(113, 113, 122);
    static final int FAINT = Color.rgb(161, 161, 170);
    static final int DANGER = Color.rgb(180, 35, 24);

    private EntryUi() {}

    static int dp(Context c, float value) {
        return Math.round(value * c.getResources().getDisplayMetrics().density);
    }

    static GradientDrawable box(Context c, int color, int stroke, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radius));
        if (stroke != Color.TRANSPARENT) d.setStroke(dp(c, 1.4f), stroke);
        return d;
    }

    /** Hoja blanca con las esquinas de arriba redondeadas. */
    static GradientDrawable sheet(Context c) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(WHITE);
        float r = dp(c, 30);
        d.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        return d;
    }

    static TextView text(Context c, String value, float sp, int color, boolean bold) {
        TextView v = new TextView(c);
        v.setText(value);
        v.setTextSize(sp);
        v.setTextColor(color);
        v.setTypeface(Typeface.create("sans-serif", bold ? Typeface.BOLD : Typeface.NORMAL));
        v.setIncludeFontPadding(false);
        v.setLineSpacing(0, 1.18f);
        return v;
    }

    /** Se hunde un poco al tocarlo; el clic sigue funcionando igual. */
    static void press(View view) {
        view.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN && v.isEnabled()) {
                v.animate().scaleX(.97f).scaleY(.97f).setDuration(70).start();
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                v.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
            }
            return false;
        });
    }

    /** Entrada suave: solo posición y transparencia, barato también en teléfonos modestos. */
    static void enter(View view, float fromDp, long delay) {
        view.setAlpha(0f);
        view.setTranslationY(dp(view.getContext(), fromDp));
        view.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(420)
                .setInterpolator(new DecelerateInterpolator(2f)).withLayer().start();
    }

    /** Barra de estado negra sobre la cabecera oscura; clara al volver al resto. */
    static void systemBars(Activity activity, boolean darkHeader) {
        Window window = activity.getWindow();
        window.setStatusBarColor(darkHeader ? INK : Color.rgb(247, 247, 247));
        window.setNavigationBarColor(darkHeader ? WHITE : Color.rgb(247, 247, 247));
        if (Build.VERSION.SDK_INT < 23) return;
        int flags = window.getDecorView().getSystemUiVisibility();
        flags = darkHeader ? flags & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR : flags | View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        window.getDecorView().setSystemUiVisibility(flags);
    }
}
