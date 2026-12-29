package com.dezgre.mobile;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.widget.Toast;

import org.json.JSONObject;

/** Consulta la última versión publicada. La descarga la hace el navegador del teléfono. */
final class AppUpdate {
    interface Result {
        /** latest es null cuando ya está al día; error no es null si no se pudo consultar. */
        void done(Latest latest, String error);
    }

    static final class Latest {
        final String version;
        final String url;
        Latest(String version, String url) { this.version = version; this.url = url; }
    }

    private AppUpdate() {}

    static long installedCode(Activity activity) {
        try {
            PackageInfo info = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
            return android.os.Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
        } catch (Exception ignored) {
            return Long.MAX_VALUE;
        }
    }

    static String installedName(Activity activity) {
        try {
            String name = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0).versionName;
            return name == null ? "" : name.replace("-preview", "");
        } catch (Exception ignored) {
            return "";
        }
    }

    static void check(final Activity activity, ApiClient api, final Result result) {
        api.get("/mobile/update", null, new ApiClient.Callback() {
            @Override public void onSuccess(final JSONObject json) {
                activity.runOnUiThread(() -> {
                    String url = json.optString("url", "");
                    boolean newer = json.optBoolean("available", false)
                            && json.optLong("versionCode", 0) > installedCode(activity)
                            && url.startsWith("https://api.dezgre.com/");
                    result.done(newer ? new Latest(json.optString("version", ""), url) : null, null);
                });
            }

            @Override public void onError(final ApiClient.ApiException error) {
                activity.runOnUiThread(() -> result.done(null, "No se pudo revisar. Verifica tu conexión."));
            }
        });
    }

    static void download(Activity activity, Latest latest) {
        try {
            activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(latest.url)));
            Toast.makeText(activity, "Cuando termine la descarga, ábrela para instalar.", Toast.LENGTH_LONG).show();
        } catch (Exception ignored) {
            Toast.makeText(activity, "No se encontró un navegador para descargar.", Toast.LENGTH_LONG).show();
        }
    }
}
