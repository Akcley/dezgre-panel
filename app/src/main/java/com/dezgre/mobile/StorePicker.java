package com.dezgre.mobile;

import android.app.Activity;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Elegir con qué tienda trabajar cuando la cuenta tiene varias. */
final class StorePicker {
    interface Listener {
        void onStore(JSONObject store);
        void onBack();
    }

    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private StorePicker() {}

    static String roleLabel(String role) {
        String value = role == null ? "" : role.trim().toUpperCase(Locale.ROOT);
        if (value.equals("ADMIN")) return "Administrador";
        if (value.equals("ASESOR")) return "Asesor";
        if (value.equals("LOGISTICA")) return "Logística";
        if (value.equals("DISENADOR")) return "Diseño";
        return value.isEmpty() ? "" : value.charAt(0) + value.substring(1).toLowerCase(Locale.ROOT);
    }

    static View build(final Activity a, JSONArray stores, final Listener listener) {
        EntryUi.systemBars(a, true);
        ScrollView scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setBackgroundColor(EntryUi.INK);
        LinearLayout page = new LinearLayout(a);
        page.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(page, new ScrollView.LayoutParams(MATCH, WRAP));

        LinearLayout hero = new LinearLayout(a);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(EntryUi.dp(a, 24), EntryUi.dp(a, 34), EntryUi.dp(a, 24), EntryUi.dp(a, 28));
        ImageView logo = new ImageView(a);
        logo.setImageResource(R.drawable.ic_logo_mono);
        hero.addView(logo, new LinearLayout.LayoutParams(EntryUi.dp(a, 46), EntryUi.dp(a, 46)));
        TextView title = EntryUi.text(a, "Elige tu tienda", 28, EntryUi.WHITE, true);
        title.setPadding(0, EntryUi.dp(a, 22), 0, EntryUi.dp(a, 9));
        hero.addView(title);
        TextView lead = EntryUi.text(a, "Tienes acceso a " + stores.length() + " tiendas. ¿Con cuál vas a trabajar ahora?", 13.5f, EntryUi.FAINT, false);
        hero.addView(lead);
        page.addView(hero, new LinearLayout.LayoutParams(MATCH, WRAP));

        LinearLayout sheet = new LinearLayout(a);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(EntryUi.sheet(a));
        sheet.setPadding(EntryUi.dp(a, 18), EntryUi.dp(a, 20), EntryUi.dp(a, 18), EntryUi.dp(a, 16));
        page.addView(sheet, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        EntryUi.enter(title, 16, 60);
        EntryUi.enter(lead, 18, 110);

        final List<View> cards = new ArrayList<>();
        for (int i = 0; i < stores.length(); i++) {
            final JSONObject store = stores.optJSONObject(i);
            if (store == null) continue;
            String name = store.optString("name", "Tienda");
            final LinearLayout card = new LinearLayout(a);
            card.setGravity(Gravity.CENTER_VERTICAL);
            card.setPadding(EntryUi.dp(a, 14), EntryUi.dp(a, 14), EntryUi.dp(a, 12), EntryUi.dp(a, 14));
            card.setBackground(EntryUi.box(a, EntryUi.WHITE, EntryUi.LINE, 20));
            card.setClickable(true);
            card.setFocusable(true);
            EntryUi.press(card);

            TextView initial = EntryUi.text(a, name.trim().isEmpty() ? "T" : name.trim().substring(0, 1).toUpperCase(Locale.ROOT), 20, EntryUi.WHITE, true);
            initial.setGravity(Gravity.CENTER);
            initial.setBackground(EntryUi.box(a, EntryUi.INK, Color.TRANSPARENT, 15));
            card.addView(initial, new LinearLayout.LayoutParams(EntryUi.dp(a, 52), EntryUi.dp(a, 52)));

            LinearLayout data = new LinearLayout(a);
            data.setOrientation(LinearLayout.VERTICAL);
            data.setPadding(EntryUi.dp(a, 14), 0, EntryUi.dp(a, 8), 0);
            TextView title1 = EntryUi.text(a, name, 17, EntryUi.INK, true);
            title1.setSingleLine(true);
            title1.setEllipsize(TextUtils.TruncateAt.END);
            data.addView(title1);
            String domain = store.optString("domain", "");
            String role = roleLabel(store.optString("role", ""));
            String detail = domain.isEmpty() || "null".equals(domain) ? role : (role.isEmpty() ? domain : role + " · " + domain);
            TextView sub = EntryUi.text(a, detail, 12.5f, EntryUi.MUTED, false);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            sub.setPadding(0, EntryUi.dp(a, 7), 0, 0);
            data.addView(sub);
            card.addView(data, new LinearLayout.LayoutParams(0, WRAP, 1f));

            FrameLayout end = new FrameLayout(a);
            final ImageView chevron = new ImageView(a);
            chevron.setImageResource(R.drawable.ic_chevron);
            end.addView(chevron, new FrameLayout.LayoutParams(EntryUi.dp(a, 20), EntryUi.dp(a, 20), Gravity.CENTER));
            final ProgressBar spinner = new ProgressBar(a);
            spinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(EntryUi.INK));
            spinner.setVisibility(View.GONE);
            end.addView(spinner, new FrameLayout.LayoutParams(EntryUi.dp(a, 22), EntryUi.dp(a, 22), Gravity.CENTER));
            card.addView(end, new LinearLayout.LayoutParams(EntryUi.dp(a, 30), EntryUi.dp(a, 40)));

            card.setOnClickListener(v -> {
                for (View other : cards) {
                    other.setEnabled(false);
                    if (other != card) other.animate().alpha(.4f).setDuration(180).start();
                }
                chevron.setVisibility(View.GONE);
                spinner.setVisibility(View.VISIBLE);
                listener.onStore(store);
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
            params.bottomMargin = EntryUi.dp(a, 12);
            sheet.addView(card, params);
            cards.add(card);
            EntryUi.enter(card, 34, 120 + i * 70L);
        }

        sheet.addView(new Space(a), new LinearLayout.LayoutParams(1, 0, 1f));
        TextView back = EntryUi.text(a, "Volver al ingreso", 14, EntryUi.MUTED, true);
        back.setGravity(Gravity.CENTER);
        back.setClickable(true);
        back.setOnClickListener(v -> listener.onBack());
        sheet.addView(back, new LinearLayout.LayoutParams(MATCH, EntryUi.dp(a, 48)));
        return scroll;
    }
}
