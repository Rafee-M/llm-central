package org.llmcentral.app.provider;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * The order in which providers are listed in Settings → Accounts → Manage accounts and in the first-start intro
 * (owner, 2026-11-06). The user drags providers there; the order is saved as a JSON list of provider ids in the
 * preference {@value #PREF}.
 *
 * <p><b>Only a display order.</b> It never changes the account menu or the order of accounts (that is
 * account/AccountStore's list, Settings → Re-order accounts), nor the order of a new install's first accounts
 * ({@link Providers#ALL}).</p>
 *
 * <p><b>Robust to updates:</b> a saved list from an older version may lack providers added later (they follow in
 * built-in order) or name one that was removed (skipped). Plain Java, tested by ProviderOrderTest.</p>
 */
public final class ProviderOrder {

    /** Preference holding the saved order, e.g. {@code ["lumo","duck",…]}; missing = {@link Providers#ALL}'s order. */
    public static final String PREF = "provider_order";

    private ProviderOrder() {
    }

    /** @return every provider exactly once: the saved order first, then any provider it doesn't name. */
    public static List<ProviderSpec> ordered(String savedJson) {
        Set<ProviderSpec> result = new LinkedHashSet<>();
        if (savedJson != null && !savedJson.isEmpty()) {
            try {
                JSONArray ids = new JSONArray(savedJson);
                for (int i = 0; i < ids.length(); i++) {
                    ProviderSpec p = Providers.find(ids.optString(i, ""));
                    if (p != null) {
                        result.add(p); // a repeated id keeps its first place
                    }
                }
            } catch (Exception e) {
                // Broken text (never written by the app): fall back to the built-in order below.
            }
        }
        result.addAll(Providers.ALL);
        return Collections.unmodifiableList(new ArrayList<>(result));
    }

    /**
     * Checks an order sent by a page.
     *
     * @return the ids, if they name every provider exactly once; otherwise {@code null} (refused, nothing saved)
     */
    public static List<String> parse(String idsJson) {
        if (idsJson == null) {
            return null;
        }
        try {
            JSONArray array = new JSONArray(idsJson);
            List<String> ids = new ArrayList<>();
            Set<String> seen = new HashSet<>();
            for (int i = 0; i < array.length(); i++) {
                Object item = array.get(i);
                if (!(item instanceof String) || Providers.find((String) item) == null || !seen.add((String) item)) {
                    return null;
                }
                ids.add((String) item);
            }
            return ids.size() == Providers.ALL.size() ? ids : null;
        } catch (Exception e) {
            return null;
        }
    }

    /** @return the ids as the JSON text saved in {@value #PREF}. */
    public static String toJson(List<String> ids) {
        return new JSONArray(ids).toString();
    }
}
