package com.dezgre.mobile;

import android.content.Context;

/** Tracks the native first-entry permission sequence; no custom permission screen. */
public final class StartupPermissionsActivity {
    private static final String PREFS = "dezgre_permissions_onboarding";
    private static final String DONE = "reviewed_native_v2";

    private StartupPermissionsActivity() {}

    static boolean reviewed(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(DONE, false);
    }

    static void markReviewed(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(DONE, true).commit();
    }
}
