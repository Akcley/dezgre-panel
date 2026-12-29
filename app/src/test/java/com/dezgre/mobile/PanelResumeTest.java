// © DEZGRE EIRL. Desarrollado por Nick Bryan.
// Todos los derechos reservados. Consulte NOTICE para las condiciones de uso.
package com.dezgre.mobile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.WebView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PanelResumeTest {
    private static final String ACCESS = "https://tienda.example/panel/access?token=uno";
    private static final String PLACE = "https://tienda.example/panel/crm-mensajes";

    private static WebView web(PanelWebActivity activity) {
        ViewGroup root = (ViewGroup) ((ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0);
        for (int i = 0; i < root.getChildCount(); i++) {
            View child = root.getChildAt(i);
            if (child instanceof WebView) return (WebView) child;
        }
        throw new AssertionError("sin WebView");
    }

    private static Intent intent() {
        return new Intent(RuntimeEnvironment.getApplication(), PanelWebActivity.class)
                .putExtra(PanelWebActivity.EXTRA_ACCESS_URL, ACCESS);
    }

    @Test
    public void comesBackWhereItWas() {
        Bundle state = new Bundle();
        state.putString("dezgre.url", PLACE);
        ActivityController<PanelWebActivity> controller =
                Robolectric.buildActivity(PanelWebActivity.class, intent()).create(state);
        assertEquals(PLACE, shadowOf(web(controller.get())).getLastLoadedUrl());
    }

    @Test
    public void survivesWhenTheSystemKillsThePage() {
        ActivityController<PanelWebActivity> controller =
                Robolectric.buildActivity(PanelWebActivity.class, intent()).setup();
        WebView first = web(controller.get());
        shadowOf(first).getWebViewClient().doUpdateVisitedHistory(first, PLACE, false);
        assertTrue(shadowOf(first).getWebViewClient().onRenderProcessGone(first, null));
        assertTrue(shadowOf(first).wasDestroyCalled());
        shadowOf(android.os.Looper.getMainLooper()).idle();
        PanelWebActivity again = controller.get();
        assertNotSame(first, web(again));
        assertEquals(PLACE, shadowOf(web(again)).getLastLoadedUrl());
    }
}
