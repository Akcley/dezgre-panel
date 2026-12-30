package com.dezgre.mobile;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Insets;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;

/**
 * Desde Android 15 la app se dibuja debajo de las barras del sistema. Aquí se reserva ese espacio
 * (barra de estado, barra inferior, muesca y teclado) y se pinta con el color de cada pantalla.
 * En Android 14 o anterior no hace nada: el sistema ya lo hace solo.
 */
final class Edges {
    private Edges() {}

    /** Colores de las barras de la pantalla: {arriba, abajo}. */
    static void bars(Window window, int top, int bottom) {
        window.setStatusBarColor(top);
        window.setNavigationBarColor(bottom);
        window.getDecorView().setTag(R.id.dezgre_bar_colors, new int[]{top, bottom});
        View content = window.getDecorView().findViewById(android.R.id.content);
        if (content != null) content.invalidate();
    }

    static void apply(Activity activity) {
        if (Build.VERSION.SDK_INT < 35) return;
        View content = activity.findViewById(android.R.id.content);
        if (content == null) return;
        content.setBackground(new Bars(activity, content));
        content.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            Insets keyboard = insets.getInsets(WindowInsets.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard.bottom));
            view.invalidate();
            return WindowInsets.CONSUMED;
        });
        content.requestApplyInsets();
    }

    private static final class Bars extends Drawable {
        private final Activity activity;
        private final View content;
        private final Paint paint = new Paint();

        Bars(Activity activity, View content) { this.activity = activity; this.content = content; }

        @Override public void draw(Canvas canvas) {
            Object tag = activity.getWindow().getDecorView().getTag(R.id.dezgre_bar_colors);
            int fallback = DezgrePreloadView.dark(activity) ? 0xFF0B0B0C : 0xFFF7F7F7;
            int[] colors = tag instanceof int[] ? (int[]) tag : new int[]{fallback, fallback};
            int width = content.getWidth(), height = content.getHeight();
            paint.setColor(colors[0]);
            canvas.drawRect(0, 0, width, height - content.getPaddingBottom(), paint);
            paint.setColor(colors[1]);
            canvas.drawRect(0, height - content.getPaddingBottom(), width, height, paint);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }
}
