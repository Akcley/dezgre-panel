package com.dezgre.mobile;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

/** Ajusta los bordes de todas las pantallas en un solo sitio. */
public final class DezgreApp extends Application implements Application.ActivityLifecycleCallbacks {
    private int visible;
    private static boolean background;

    /** true una sola vez después de que la app estuvo en segundo plano. */
    static boolean consumeBackground() {
        boolean was = background;
        background = false;
        return was;
    }

    @Override public void onCreate() {
        super.onCreate();
        registerActivityLifecycleCallbacks(this);
    }

    @Override public void onActivityPostCreated(Activity activity, Bundle state) { Edges.apply(activity); }
    @Override public void onActivityCreated(Activity activity, Bundle state) { }
    @Override public void onActivityStarted(Activity activity) { visible++; }
    @Override public void onActivityResumed(Activity activity) { }
    @Override public void onActivityPaused(Activity activity) { }
    @Override public void onActivityStopped(Activity activity) {
        if (--visible <= 0 && !activity.isChangingConfigurations()) background = true;
    }
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }
    @Override public void onActivityDestroyed(Activity activity) { }
}
