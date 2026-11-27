package org.llmcentral.app.ui;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Settings → Behaviour → "Swipe to switch accounts" (PROJECT.md R-SW-4, roadmap card F; on by default) and the rule
 * that turns a slide on the bar into "next" or "previous" account. The gesture itself is read by {@link SwipeBar};
 * which account is next comes from {@link SwitcherModel#neighbour} (the account menu's own list and order).
 *
 * <p>Direction, as when turning pages: the finger moves to the <b>left</b> → the <b>next</b> account; to the right →
 * the previous one. Plain Java apart from the settings file, so BarSwipeTest checks it on the computer.</p>
 */
public final class BarSwipe {

    /** Preference key in {@code duck_assist_prefs}; missing = on. */
    public static final String PREF = "swipe_switch_accounts";
    /** A slide at least this long switches even when the finger stops before lifting. */
    public static final int MIN_DISTANCE_DP = 56;

    private BarSwipe() {
    }

    public static boolean isOn(Context context) {
        return prefs(context).getBoolean(PREF, true);
    }

    public static void setOn(Context context, boolean on) {
        prefs(context).edit().putBoolean(PREF, on).apply();
    }

    /**
     * What a finished horizontal slide means.
     *
     * @param dx               how far the finger moved, in pixels (negative = to the left)
     * @param velocityX        its speed when lifted, pixels per second (negative = to the left)
     * @param minDistance      {@link #MIN_DISTANCE_DP} in pixels
     * @param minFlingVelocity Android's minimum fling speed ({@code ViewConfiguration.getScaledMinimumFlingVelocity})
     * @return +1 = next account, -1 = previous, 0 = nothing (too short and too slow, or a flick back)
     */
    public static int step(float dx, float velocityX, float minDistance, float minFlingVelocity) {
        boolean farEnough = Math.abs(dx) >= minDistance;
        boolean flicked = Math.abs(velocityX) >= minFlingVelocity && dx != 0 && (velocityX < 0) == (dx < 0);
        if (!farEnough && !flicked) {
            return 0;
        }
        return dx < 0 ? 1 : -1;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("duck_assist_prefs", Context.MODE_PRIVATE);
    }
}
