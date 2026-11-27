package com.dezgre.mobile;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import static org.junit.Assert.*;
@RunWith(RobolectricTestRunner.class)
public class StartupPermissionsActivityTest {
    @Test public void reviewIsNotImplicitlyGranted() {
        android.content.Context context=RuntimeEnvironment.getApplication();
        context.getSharedPreferences("dezgre_permissions_onboarding",0).edit().clear().commit();
        assertFalse(StartupPermissionsActivity.reviewed(context));
        context.getSharedPreferences("dezgre_permissions_onboarding",0).edit().putBoolean("reviewed_v1",true).commit();
        assertFalse(StartupPermissionsActivity.reviewed(context));
        StartupPermissionsActivity.markReviewed(context);
        assertTrue(StartupPermissionsActivity.reviewed(context));
        context.getSharedPreferences("dezgre_permissions_onboarding",0).edit().clear().commit();
    }
}
