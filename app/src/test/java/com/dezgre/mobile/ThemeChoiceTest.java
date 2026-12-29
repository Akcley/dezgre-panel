// © DEZGRE EIRL. Desarrollado por Nick Bryan.
// Todos los derechos reservados. Consulte NOTICE para las condiciones de uso.
package com.dezgre.mobile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ThemeChoiceTest {
    private Context context() {
        return RuntimeEnvironment.getApplication();
    }

    @Test
    public void systemFollowsThePhone() {
        DezgrePreloadView.rememberChoice(context(), "system");
        RuntimeEnvironment.setQualifiers("night");
        assertTrue(DezgrePreloadView.dark(context()));
        RuntimeEnvironment.setQualifiers("notnight");
        assertFalse(DezgrePreloadView.dark(context()));
    }

    @Test
    public void lightAndDarkIgnoreThePhone() {
        RuntimeEnvironment.setQualifiers("night");
        DezgrePreloadView.rememberChoice(context(), "light");
        DezgrePreloadView.rememberDark(context(), false);
        assertFalse(DezgrePreloadView.dark(context()));
        DezgrePreloadView.rememberChoice(context(), "otra cosa");
        assertEquals("light", DezgrePreloadView.choice(context()));
    }
}
