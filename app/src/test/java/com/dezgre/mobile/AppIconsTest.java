// © DEZGRE EIRL. Desarrollado por Nick Bryan.
// Todos los derechos reservados. Consulte NOTICE para las condiciones de uso.
package com.dezgre.mobile;

import static org.junit.Assert.assertEquals;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ResolveInfo;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.ArrayList;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AppIconsTest {
    private Context context() {
        return RuntimeEnvironment.getApplication();
    }

    /** Lo que vería la pantalla de inicio: las entradas de arranque encendidas. */
    private List<String> launchers() {
        Intent main = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                .setPackage(context().getPackageName());
        List<String> names = new ArrayList<>();
        for (ResolveInfo found : context().getPackageManager().queryIntentActivities(main, 0)) {
            names.add(found.activityInfo.name);
        }
        return names;
    }

    private void switchTo(String choice, String expected) {
        AppIcons.choose(context(), choice);
        AppIcons.apply(context());
        assertEquals(java.util.Collections.singletonList("com.dezgre.mobile." + expected), launchers());
    }

    @Test
    public void thereIsAlwaysExactlyOneIcon() {
        assertEquals("original", AppIcons.chosen(context()));
        // El nombre de siempre sigue siendo el arranque: el ícono ya puesto no se pierde al actualizar.
        assertEquals(java.util.Collections.singletonList("com.dezgre.mobile.MainActivity"), launchers());
        switchTo("claro", "IconClaro");
        switchTo("oscuro", "IconOscuro");
        switchTo("original", "MainActivity");
        switchTo("oscuro", "IconOscuro");
    }

    @Test
    public void unknownChoicesAreIgnored() {
        AppIcons.choose(context(), "morado");
        assertEquals("original", AppIcons.chosen(context()));
    }
}
