package org.llmcentral.app.web;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public class CacheCleanupTest {

    private static final long DAY = 24L * 60 * 60 * 1000;
    private static final long NOW = 1_000L * DAY;
    private static final Set<String> NONE_OPEN = Collections.emptySet();

    @Test
    public void unknownContainersStartTheirClockAndAreNotEmptied() throws Exception {
        CacheCleanup.Plan plan = CacheCleanup.plan(null, Arrays.asList("acct_a", "acct_b"), NONE_OPEN, NOW);
        assertTrue(plan.toEmpty.isEmpty());
        JSONObject saved = new JSONObject(plan.json);
        assertEquals(NOW, saved.getLong("acct_a"));
        assertEquals(NOW, saved.getLong("acct_b"));
    }

    @Test
    public void idleForAWeekIsEmptiedOnceAndMarked() throws Exception {
        String json = new JSONObject().put("acct_old", NOW - 7 * DAY).put("acct_new", NOW - 6 * DAY).toString();
        CacheCleanup.Plan plan = CacheCleanup.plan(json, Arrays.asList("acct_old", "acct_new"), NONE_OPEN, NOW);
        assertEquals(Collections.singletonList("acct_old"), plan.toEmpty);
        assertEquals(0, new JSONObject(plan.json).getLong("acct_old"));
        // Next day: already emptied, so not again.
        assertTrue(CacheCleanup.plan(plan.json, Arrays.asList("acct_old", "acct_new"), NONE_OPEN, NOW + 1)
                .toEmpty.isEmpty());
    }

    @Test
    public void openTabsAndDuckAreNeverEmptied() throws Exception {
        String json = new JSONObject().put("acct_a", NOW - 30 * DAY).toString();
        Set<String> open = new HashSet<>(Collections.singletonList("acct_a"));
        assertTrue(CacheCleanup.plan(json, Arrays.asList("acct_a", "Default"), open, NOW).toEmpty.isEmpty());
        assertFalse(new JSONObject(CacheCleanup.plan(json, Arrays.asList("acct_a", "Default"), open, NOW).json)
                .has("Default"));
    }

    @Test
    public void removedContainersAreDroppedAndClockGoingBackRestarts() throws Exception {
        String json = new JSONObject().put("acct_gone", NOW - 30 * DAY).put("acct_future", NOW + 30 * DAY).toString();
        CacheCleanup.Plan plan = CacheCleanup.plan(json, Collections.singletonList("acct_future"), NONE_OPEN, NOW);
        assertTrue(plan.toEmpty.isEmpty());
        JSONObject saved = new JSONObject(plan.json);
        assertFalse(saved.has("acct_gone"));
        assertEquals(NOW, saved.getLong("acct_future"));
    }

    @Test
    public void markUsedWritesAtMostHourlyAndIgnoresDuck() throws Exception {
        assertNull(CacheCleanup.markUsed(null, null, NOW)); // duck.ai: no container name
        String first = CacheCleanup.markUsed(null, "acct_a", NOW);
        assertEquals(NOW, new JSONObject(first).getLong("acct_a"));
        assertNull(CacheCleanup.markUsed(first, "acct_a", NOW + 59 * 60 * 1000));
        String later = CacheCleanup.markUsed(first, "acct_a", NOW + 60 * 60 * 1000);
        assertEquals(NOW + 60 * 60 * 1000, new JSONObject(later).getLong("acct_a"));
        // An emptied account (0) that is shown again gets its time back at once.
        String emptied = new JSONObject().put("acct_a", 0).toString();
        assertEquals(NOW, new JSONObject(CacheCleanup.markUsed(emptied, "acct_a", NOW)).getLong("acct_a"));
        // Damaged JSON is treated as empty, never as a crash.
        assertEquals(NOW, new JSONObject(CacheCleanup.markUsed("{oops", "acct_a", NOW)).getLong("acct_a"));
    }

    @Test
    public void isDueOncePerDay() {
        assertTrue(CacheCleanup.isDue(0, NOW));
        assertFalse(CacheCleanup.isDue(NOW - DAY + 1, NOW));
        assertTrue(CacheCleanup.isDue(NOW - DAY, NOW));
        assertTrue(CacheCleanup.isDue(NOW + 1, NOW)); // clock went back
    }
}
