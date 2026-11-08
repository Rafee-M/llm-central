package org.llmcentral.app.web;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;

import org.junit.Test;
import org.llmcentral.app.MapPrefs;

import java.util.HashMap;

/** Appearance → "Reduce animations" ({@link ReduceMotion}): on unless the user turns it off (owner, 2026-11-06). */
public class ReduceMotionTest {

    @Test
    public void missingSettingMeansOn() {
        // A new install, and every existing one after the update, tells the sites to reduce motion.
        assertTrue(ReduceMotion.isOn(new MapPrefs(new HashMap<>())));
    }

    @Test
    public void theUsersChoiceIsKept() {
        SharedPreferences prefs = new MapPrefs(new HashMap<>());
        ReduceMotion.setOn(prefs, false);
        assertFalse(ReduceMotion.isOn(prefs));
        ReduceMotion.setOn(prefs, true);
        assertTrue(ReduceMotion.isOn(prefs));
    }
}
