package org.llmcentral.app.provider;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The provider order of Settings → Manage accounts and the intro ({@link ProviderOrder}, owner 2026-11-06). */
public class ProviderOrderTest {

    private static String ids(List<ProviderSpec> providers) {
        StringBuilder sb = new StringBuilder();
        for (ProviderSpec p : providers) {
            sb.append(sb.length() == 0 ? "" : ",").append(p.id);
        }
        return sb.toString();
    }

    private static final String DEFAULT = "duck,chatgpt,claude,deepseek,zai,gemini,venice,lumo,brave";

    @Test
    public void nothingSavedMeansTheBuiltInOrder() {
        assertEquals(DEFAULT, ids(ProviderOrder.ordered(null)));
        assertEquals(DEFAULT, ids(ProviderOrder.ordered("")));
        assertEquals(DEFAULT, ids(ProviderOrder.ordered("not json")));
    }

    @Test
    public void savedOrderFirstThenProvidersItDoesNotKnow() {
        // Saved by an older version (no Brave yet), with an id that no longer exists and a duplicate:
        // the saved order is kept, unknown and repeated ids are skipped, newer providers follow in built-in order.
        assertEquals("lumo,duck,claude,chatgpt,deepseek,zai,gemini,venice,brave",
                ids(ProviderOrder.ordered("[\"lumo\",\"gone\",\"duck\",\"claude\",\"lumo\"]")));
    }

    @Test
    public void parseAcceptsOnlyAWholeReordering() {
        List<String> all = new ArrayList<>();
        for (ProviderSpec p : Providers.ALL) {
            all.add(p.id);
        }
        Collections.reverse(all);
        assertEquals(all, ProviderOrder.parse(ProviderOrder.toJson(all)));
        assertNull("one missing", ProviderOrder.parse(ProviderOrder.toJson(all.subList(1, all.size()))));
        List<String> extra = new ArrayList<>(all);
        extra.add("gone");
        assertNull("unknown id", ProviderOrder.parse(ProviderOrder.toJson(extra)));
        List<String> twice = new ArrayList<>(all);
        twice.set(0, twice.get(1));
        assertNull("duplicate", ProviderOrder.parse(ProviderOrder.toJson(twice)));
        assertNull(ProviderOrder.parse(null));
        assertNull(ProviderOrder.parse("{\"a\":1}"));
        assertNull(ProviderOrder.parse("[1,2]"));
    }
}
