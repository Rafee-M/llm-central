package org.llmcentral.app.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.ContextWrapper;
import android.content.SharedPreferences;

import org.junit.Test;
import org.llmcentral.app.MapPrefs;

import java.util.HashMap;
import java.util.Map;

/** "Swipe to switch accounts": its default and the slide → next/previous rule (BarSwipe). */
public class BarSwipeTest {

    private static final float DISTANCE = 150f; // 56dp at 2.75x
    private static final float FLING = 137f;    // a typical minimum fling speed (px/s)

    /** A Context whose settings file is a plain map (as in BarPositionTest). */
    private static final class MapContext extends ContextWrapper {
        final Map<String, Object> values = new HashMap<>();

        MapContext() {
            super(null);
        }

        @Override
        public SharedPreferences getSharedPreferences(String name, int mode) {
            return new MapPrefs(values);
        }
    }

    @Test
    public void onUntilTheUserTurnsItOff() {
        MapContext context = new MapContext();
        assertTrue(BarSwipe.isOn(context));
        BarSwipe.setOn(context, false);
        assertFalse(BarSwipe.isOn(context));
    }

    @Test
    public void aLongSlideSwitchesEvenWithoutSpeed() {
        assertEquals(1, BarSwipe.step(-160f, 0f, DISTANCE, FLING));   // finger to the left = next
        assertEquals(-1, BarSwipe.step(160f, 0f, DISTANCE, FLING));   // to the right = previous
    }

    @Test
    public void aShortQuickFlickSwitchesAShortSlowSlideDoesNot() {
        assertEquals(1, BarSwipe.step(-40f, -900f, DISTANCE, FLING));
        assertEquals(-1, BarSwipe.step(40f, 900f, DISTANCE, FLING));
        assertEquals(0, BarSwipe.step(-40f, -50f, DISTANCE, FLING));
    }

    @Test
    public void aFlickBackCancels() {
        // Slid a little to the left, then flicked back to the right before lifting: the user changed their mind.
        assertEquals(0, BarSwipe.step(-40f, 900f, DISTANCE, FLING));
        assertEquals(0, BarSwipe.step(0f, 900f, DISTANCE, FLING));
    }
}
