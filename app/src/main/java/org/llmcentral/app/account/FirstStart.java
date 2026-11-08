package org.llmcentral.app.account;

import org.json.JSONArray;
import org.json.JSONObject;
import org.llmcentral.app.provider.ProviderOrder;
import org.llmcentral.app.provider.ProviderSpec;
import org.llmcentral.app.provider.Providers;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The rules of the first-start intro (ui/IntroWindow + assets/intro.html, owner 2026-11-06): who sees it, and what the
 * user's choice of providers does. Plain Java, tested by FirstStartTest.
 *
 * <p><b>Who sees it:</b> only a new install. Saved accounts alone can't tell (the app saves the account list only
 * after a change, so a 1.0.0 user who never changed it has none saved), so Android's own install record decides too: an
 * app that was updated has {@code lastUpdateTime > firstInstallTime}
 * (https://developer.android.com/reference/android/content/pm/PackageInfo#lastUpdateTime).</p>
 *
 * <p><b>What the choice does:</b> a provider switched off gets no first account (its default account is removed
 * before it was ever opened, so nothing of it exists yet); it can still be added later in Settings → Accounts.
 * duck.ai always stays (it can't be removed). The dragged order becomes the provider order of Manage accounts
 * (provider/ProviderOrder); the account menu keeps the built-in order of the first accounts.</p>
 */
public final class FirstStart {

    /** Preference: true once the intro was finished (or skipped because the app was already in use). */
    public static final String PREF_DONE = "intro_done";

    /** What the intro page sent, checked. */
    public static final class Choice {
        /** Provider ids that keep their first account; always contains duck.ai. */
        public final Set<String> enabled;
        /** The provider order, or {@code null} if the page's order wasn't complete (then nothing is saved). */
        public final List<String> order;

        Choice(Set<String> enabled, List<String> order) {
            this.enabled = Collections.unmodifiableSet(enabled);
            this.order = order;
        }
    }

    private FirstStart() {
    }

    /**
     * @param introDone          {@link #PREF_DONE}
     * @param hasSavedAccounts   the account list was saved before ({@link AccountStore#PREF_KEY} exists)
     * @param firstInstallTime   PackageInfo.firstInstallTime
     * @param lastUpdateTime     PackageInfo.lastUpdateTime
     * @return true if the intro should be shown now
     */
    public static boolean shouldShow(boolean introDone, boolean hasSavedAccounts, long firstInstallTime,
                                     long lastUpdateTime) {
        return !introDone && !hasSavedAccounts && firstInstallTime == lastUpdateTime;
    }

    /** Removes the accounts of every provider not in {@code enabledIds} (never duck.ai). @return the removed accounts */
    public static List<Account> keepProviders(AccountStore store, Set<String> enabledIds) {
        List<Account> removed = new ArrayList<>();
        for (Account a : store.all()) {
            if (!a.isDuck() && !enabledIds.contains(a.providerId) && store.remove(a.id) != null) {
                removed.add(a);
            }
        }
        return removed;
    }

    /**
     * Reads the page's answer {@code {"enabled":["claude",…],"order":["duck",…]}}.
     *
     * @return the checked choice (unknown ids dropped, duck.ai added), or {@code null} if the text isn't that shape
     */
    public static Choice parse(String json) {
        if (json == null) {
            return null;
        }
        try {
            JSONObject root = new JSONObject(json);
            JSONArray list = root.getJSONArray("enabled");
            Set<String> enabled = new HashSet<>();
            enabled.add(Providers.DUCK_ID);
            for (int i = 0; i < list.length(); i++) {
                ProviderSpec p = Providers.find(list.optString(i, ""));
                if (p != null) {
                    enabled.add(p.id);
                }
            }
            JSONArray order = root.optJSONArray("order");
            return new Choice(enabled, order == null ? null : ProviderOrder.parse(order.toString()));
        } catch (Exception e) {
            return null;
        }
    }
}
