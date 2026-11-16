package org.llmcentral.app.web;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * Empties the website cache of accounts nobody opened for a week (2026-11-16, R-PERF-3 point 2; plan
 * {@code docs/superpowers/plans/2026-11-16-cache-review.md}). Logins stay: cookies are not in the cache.
 *
 * <p><b>Why:</b> every account container keeps its own cache, up to 40 MB of site files plus up to 2 × 20 MB of
 * compiled code (web/Profiles; Chromium {@code GetGeneratedCodeCacheSettings}). Each cache fills to its limit and
 * stays there, and the total is the <i>sum over all accounts ever opened</i>. Shrinking the limit would slow every
 * load (measured: 1.5–15 MB more downloads and up to 4 s on a slow phone); emptying only the accounts you don't use
 * bounds the total without slowing the ones you do.</p>
 *
 * <p><b>Bookkeeping</b> (pref {@link #PREF_USED}, JSON): {@code {"acct_<id>": last-used time in ms}}, and {@code 0} =
 * "already emptied since it was last used" (so it is never emptied twice). A container the list doesn't know yet starts
 * its clock now: after an update to this version nothing is emptied before a week has passed.</p>
 *
 * <p>Plain Java (no android.*), so CacheCleanupTest checks the rules on the computer. MainActivity does the Android
 * part: {@code onTabShown} calls {@link #markUsed}; a check shortly after start calls {@link #plan} when
 * {@link #isDue}, then web/Profiles.clearCaches.</p>
 */
public final class CacheCleanup {

    /** Pref (in {@code duck_assist_prefs}): last-used times per container, see the class comment. */
    public static final String PREF_USED = "cache_used_at";
    /** Pref: when the check last ran (ms). */
    public static final String PREF_CHECKED = "cache_checked_at";

    /** An account not opened for this long gets its cache emptied (7 days). Change here to tune it. */
    public static final long IDLE_MS = 7L * 24 * 60 * 60 * 1000;
    /** The check runs at most this often (1 day): it is cheap, but emptying needs a short-lived WebView per account. */
    public static final long CHECK_EVERY_MS = 24L * 60 * 60 * 1000;
    /** Switching tabs records the time at most once an hour per account (no settings write on every switch). */
    static final long RECORD_EVERY_MS = 60L * 60 * 1000;

    /** Only account containers ({@code Account.profileName()}); duck.ai's default container is left alone. */
    private static final String PREFIX = "acct_";

    private CacheCleanup() {
    }

    /** What {@link #plan} decided. */
    public static final class Plan {
        /** Containers to empty now. */
        public final List<String> toEmpty;
        /** The new {@link #PREF_USED} value to save. */
        public final String json;

        Plan(List<String> toEmpty, String json) {
            this.toEmpty = Collections.unmodifiableList(toEmpty);
            this.json = json;
        }
    }

    /**
     * An account's tab was shown: remember the time.
     *
     * @param json    the saved {@link #PREF_USED} value (null = none yet)
     * @param profile the container's name, null for duck.ai (nothing to record)
     * @return the new value to save, or null if nothing needs saving (recorded less than an hour ago)
     */
    public static String markUsed(String json, String profile, long now) {
        if (profile == null || !profile.startsWith(PREFIX)) {
            return null;
        }
        JSONObject map = parse(json);
        long last = map.optLong(profile, 0);
        if (last > 0 && last <= now && now - last < RECORD_EVERY_MS) {
            return null;
        }
        put(map, profile, now);
        return map.toString();
    }

    /**
     * Decides which containers to empty.
     *
     * @param json     the saved {@link #PREF_USED} value (null = none yet)
     * @param profiles every container that exists (ProfileStore); names not starting with {@code acct_} are skipped,
     *                 and saved entries for containers that no longer exist are dropped
     * @param open     containers with a loaded tab on this screen: never emptied (they are in use)
     */
    public static Plan plan(String json, Collection<String> profiles, Set<String> open, long now) {
        JSONObject saved = parse(json);
        JSONObject next = new JSONObject();
        List<String> toEmpty = new ArrayList<>();
        for (String name : profiles) {
            if (name == null || !name.startsWith(PREFIX)) {
                continue;
            }
            long last = saved.has(name) ? saved.optLong(name, now) : now; // unknown: the clock starts now
            if (last > now) {
                last = now; // the phone's clock went back: start again rather than wait for years
            }
            if (last > 0 && now - last >= IDLE_MS && !open.contains(name)) {
                toEmpty.add(name);
                last = 0;
            }
            put(next, name, last);
        }
        return new Plan(toEmpty, next.toString());
    }

    /** @return true if the check should run now (never ran, a day has passed, or the clock went back). */
    public static boolean isDue(long lastChecked, long now) {
        return lastChecked <= 0 || now < lastChecked || now - lastChecked >= CHECK_EVERY_MS;
    }

    private static JSONObject parse(String json) {
        if (json == null || json.isEmpty()) {
            return new JSONObject();
        }
        try {
            return new JSONObject(json);
        } catch (JSONException e) {
            return new JSONObject(); // damaged: start the clocks again (empties nothing early)
        }
    }

    private static void put(JSONObject map, String key, long value) {
        try {
            map.put(key, value);
        } catch (JSONException e) {
            throw new IllegalStateException(e); // only for non-finite doubles; a long can't cause it
        }
    }
}
