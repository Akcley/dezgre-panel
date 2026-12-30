package com.dezgre.mobile;

import static org.junit.Assert.assertEquals;

import android.app.Activity;
import android.graphics.Insets;
import android.view.View;
import android.view.WindowInsets;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
public class EdgesTest {
    private static View screen(int keyboard) {
        Activity activity = Robolectric.buildActivity(Activity.class).create().get();
        Edges.apply(activity);
        View content = activity.findViewById(android.R.id.content);
        content.dispatchApplyWindowInsets(new WindowInsets.Builder()
                .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, 90, 0, 0))
                .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, 48))
                .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, keyboard))
                .build());
        return content;
    }

    @Test @Config(sdk = 36) public void leavesRoomForTheSystemBars() {
        View content = screen(0);
        assertEquals(90, content.getPaddingTop());
        assertEquals(48, content.getPaddingBottom());
    }

    @Test @Config(sdk = 35) public void leavesRoomForTheKeyboard() {
        assertEquals(800, screen(800).getPaddingBottom());
    }

    @Test @Config(sdk = 34) public void leavesOlderAndroidAlone() {
        assertEquals(0, screen(800).getPaddingTop());
    }
}
