// © DEZGRE EIRL. Desarrollado por Nick Bryan.
// Todos los derechos reservados. Consulte NOTICE para las condiciones de uso.
package com.dezgre.mobile;

import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;

/** El ícono de la pantalla de inicio. Cada opción es un alias de la misma pantalla de arranque. */
final class AppIcons {
    static final String OPTIONS = "original,claro,oscuro";
    private static final String[][] ALIASES = {
            {"original", "MainActivity"}, {"claro", "IconClaro"}, {"oscuro", "IconOscuro"}};

    private AppIcons() {
    }

    private static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("app_icon", Context.MODE_PRIVATE);
    }

    static String chosen(Context context) {
        return preferences(context).getString("choice", "original");
    }

    static void choose(Context context, String choice) {
        for (String[] alias : ALIASES) {
            if (alias[0].equals(choice)) preferences(context).edit().putString("choice", choice).apply();
        }
    }

    /** Enciende el elegido antes de apagar los demás, para que la app nunca quede sin ícono. */
    static void apply(Context context) {
        String chosen = chosen(context);
        for (String[] alias : ALIASES) if (alias[0].equals(chosen)) set(context, alias, true);
        for (String[] alias : ALIASES) if (!alias[0].equals(chosen)) set(context, alias, false);
    }

    private static void set(Context context, String[] alias, boolean enabled) {
        PackageManager manager = context.getPackageManager();
        ComponentName name = new ComponentName(context.getPackageName(), "com.dezgre.mobile." + alias[1]);
        int current = manager.getComponentEnabledSetting(name);
        boolean now = current == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                || (current == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && "original".equals(alias[0]));
        if (now == enabled) return;
        manager.setComponentEnabledSetting(name, enabled
                ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                : PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
    }
}
