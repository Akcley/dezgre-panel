// © DEZGRE EIRL. Desarrollado por Nick Bryan.
// Todos los derechos reservados. Consulte NOTICE para las condiciones de uso.
package com.dezgre.mobile;

import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.Uri;
import android.view.View;
import android.webkit.CookieManager;
import android.widget.RemoteViews;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/** Widgets de la pantalla de inicio. El servidor decide qué ve cada rol. */
public class DezgreWidgets extends AppWidgetProvider {
    private static final String PREFS = "dezgre_widgets";
    private static final Class<?>[] KINDS = {Ventas.class, Pedidos.class, Logistica.class, Diseno.class, Alertas.class, Dato1.class, Dato2.class, Lista.class,
            Mimes.class, Puesto.class, Ultimos.class, Shalom.class, Moto.class, Urgente.class, Publicaciones.class, Responder.class, Actividad.class};
    private static final String[] KEYS = {"ventas", "pedidos", "logistica", "diseno", "alertas", "dato1", "dato2", "lista",
            "mimes", "puesto", "ultimos", "shalom", "moto", "urgente", "publicaciones", "responder", "actividad"};
    private static final String[] TITLES = {"Ventas de hoy", "Pedidos de hoy", "Por atender", "Mis páginas", "Alertas", "Este mes", "Hoy", "Mi lista",
            "Mi mes", "Mi puesto", "Mis últimos pedidos", "Shalom", "Moto", "Urgente", "Hoy", "Sin responder", "Actividad"};
    private static final String[] EVENTS = {"ORDER_RECEIVED", "ORDER_RECEIVED", "ORDER_RECEIVED", "PRODUCT_REVIEW_CREATED", "WHATSAPP_CONNECTION_DISCONNECTED", "ORDER_RECEIVED", "ORDER_RECEIVED", "ORDER_RECEIVED",
            "ORDER_RECEIVED", "ORDER_RECEIVED", "ORDER_RECEIVED", "ORDER_RECEIVED", "ORDER_RECEIVED", "ORDER_RECEIVED", "PRODUCT_REVIEW_CREATED", "PRODUCT_REVIEW_CREATED", "PRODUCT_REVIEW_CREATED"};
    // S: dato pequeño, L: lista, el resto es la tarjeta grande.
    private static final String SHAPES = "BBBBBSSLSSLSSLSSL";
    private static final int[] DOTS = {R.id.w_dot1, R.id.w_dot2, R.id.w_dot3, R.id.w_dot4};
    private static final int[] LABELS = {R.id.w_label1, R.id.w_label2, R.id.w_label3, R.id.w_label4};
    private static final int[] STATS = {R.id.w_stat1, R.id.w_stat2, R.id.w_stat3, R.id.w_stat4};
    private static final int[] COLS = {R.id.w_col1, R.id.w_col2, R.id.w_col3, R.id.w_col4};

    public static final class Ventas extends DezgreWidgets {}
    public static final class Pedidos extends DezgreWidgets {}
    public static final class Logistica extends DezgreWidgets {}
    public static final class Diseno extends DezgreWidgets {}
    public static final class Alertas extends DezgreWidgets {}
    public static final class Dato1 extends DezgreWidgets {}
    public static final class Dato2 extends DezgreWidgets {}
    public static final class Lista extends DezgreWidgets {}
    public static final class Mimes extends DezgreWidgets {}
    public static final class Puesto extends DezgreWidgets {}
    public static final class Ultimos extends DezgreWidgets {}
    public static final class Shalom extends DezgreWidgets {}
    public static final class Moto extends DezgreWidgets {}
    public static final class Urgente extends DezgreWidgets {}
    public static final class Publicaciones extends DezgreWidgets {}
    public static final class Responder extends DezgreWidgets {}
    public static final class Actividad extends DezgreWidgets {}

    @Override
    public void onUpdate(Context context, AppWidgetManager manager, int[] ids) {
        PendingResult pending = goAsync();
        new Thread(() -> {
            try {
                load(context.getApplicationContext());
            } finally {
                pending.finish();
            }
        }).start();
    }

    /** El panel recuerda de qué tienda leer. */
    static void remember(Context context, String url) {
        Uri uri = url == null ? null : Uri.parse(url);
        if (uri == null || !"https".equals(uri.getScheme()) || uri.getHost() == null) return;
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("origin", "https://" + uri.getEncodedAuthority()).apply();
    }

    static void refresh(Context context) {
        Context app = context.getApplicationContext();
        AppWidgetManager manager = AppWidgetManager.getInstance(app);
        for (Class<?> kind : KINDS) {
            if (manager.getAppWidgetIds(new ComponentName(app, kind)).length > 0) {
                new Thread(() -> load(app)).start();
                return;
            }
        }
    }

    private static synchronized void load(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String origin = prefs.getString("origin", "");
        String json = prefs.getString("json", "");
        String problem = "";
        try {
            String cookie = origin.isEmpty() ? null : CookieManager.getInstance().getCookie(origin);
            if (cookie == null) {
                json = "";
                problem = "Abre DEZGRE para iniciar sesión";
            } else {
                HttpURLConnection http = (HttpURLConnection) new URL(origin + "/api/panel/widgets").openConnection();
                http.setRequestProperty("Cookie", cookie);
                http.setInstanceFollowRedirects(false);
                http.setConnectTimeout(8000);
                http.setReadTimeout(8000);
                int status = http.getResponseCode();
                if (status == 200) {
                    try (InputStream in = http.getInputStream(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
                        byte[] chunk = new byte[4096];
                        for (int read; (read = in.read(chunk)) > 0; ) out.write(chunk, 0, read);
                        json = new String(out.toByteArray(), StandardCharsets.UTF_8);
                    }
                } else if (status == 401 || status == 403) {
                    json = "";
                    problem = "Abre DEZGRE para iniciar sesión";
                }
                http.disconnect();
            }
            prefs.edit().putString("json", json).apply();
        } catch (Exception ignored) {
            // Sin Internet: se queda con lo último que se vio.
        }
        paint(context, json, problem);
    }

    private static boolean whatsappDown(JSONObject card) {
        JSONArray stats = card == null ? null : card.optJSONArray("stats");
        for (int i = 0; stats != null && i < stats.length(); i++) {
            JSONObject stat = stats.optJSONObject(i);
            if (stat != null && stat.optString("label").startsWith("WhatsApp") && !"0".equals(stat.optString("value"))) return true;
        }
        return false;
    }

    private static void paint(Context context, String json, String problem) {
        AppWidgetManager manager = AppWidgetManager.getInstance(context);
        JSONObject cards = null;
        try {
            if (!json.isEmpty()) cards = new JSONObject(json).getJSONObject("cards");
        } catch (Exception ignored) { }
        for (int kind = 0; kind < KINDS.length; kind++) {
            int[] ids = manager.getAppWidgetIds(new ComponentName(context, KINDS[kind]));
            if (ids.length == 0) continue;
            JSONObject card = cards == null ? null : cards.optJSONObject(KEYS[kind]);
            boolean small = SHAPES.charAt(kind) == 'S', list = SHAPES.charAt(kind) == 'L';
            RemoteViews views = new RemoteViews(context.getPackageName(),
                    small ? R.layout.widget_small : list ? R.layout.widget_list : R.layout.widget);
            views.setTextViewText(R.id.w_title, card == null ? TITLES[kind] : card.optString("title"));
            if (!small) views.setTextViewText(R.id.w_badge, card == null ? "" : card.optString("badge"));
            if (!list) views.setTextViewText(R.id.w_value, card == null ? "—" : card.optString("value"));
            views.setTextViewText(R.id.w_sub, card != null ? card.optString("sub")
                    : cards != null ? "No disponible para tu rol"
                    : problem.isEmpty() ? "Abre DEZGRE para actualizar" : problem);
            boolean bar = card != null && card.has("progress");
            if (!list) views.setViewVisibility(R.id.w_bar_box, bar ? View.VISIBLE : View.GONE);
            if (!list && bar) views.setProgressBar(R.id.w_bar, 100, card.optInt("progress"), false);
            JSONArray stats = card == null ? null : card.optJSONArray("stats");
            for (int i = 0; i < (small ? 0 : list ? 4 : 3); i++) {
                JSONObject stat = stats == null ? null : stats.optJSONObject(i);
                views.setViewVisibility(COLS[i], stat == null ? View.INVISIBLE : View.VISIBLE);
                if (stat == null) continue;
                views.setTextViewText(LABELS[i], stat.optString("label"));
                views.setTextViewText(STATS[i], stat.optString("value"));
                try {
                    views.setTextColor(DOTS[i], Color.parseColor(stat.optString("color")));
                } catch (Exception ignored) { }
            }
            // Tocar el widget abre la app en lo que muestra.
            Intent open = new Intent(context, AppActivity.class)
                    .setAction("com.dezgre.mobile.WIDGET_" + kind)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    .putExtra(DezgreNotificationManager.EXTRA_EVENT_TYPE,
                            // Alertas solo lleva a Conexiones si hay un WhatsApp caído.
                            card != null && card.has("event") ? card.optString("event")
                                    : kind == 4 && !whatsappDown(card) ? "NOTIFICATION_TEST" : EVENTS[kind]);
            views.setOnClickPendingIntent(R.id.w_root, PendingIntent.getActivity(context, 9100 + kind, open,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE));
            for (int id : ids) manager.updateAppWidget(id, views);
        }
    }
}
