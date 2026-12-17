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
 * <p><b>What the choice does</b> ({@link #apply}): a provider switched off gets no first account (its default account
 * is removed before it was ever opened, so nothing of it exists yet); it can still be added later in Settings →
 * Accounts. duck.ai can't be removed (AccountStore's rule), so switching it off <b>hides</b> it: it leaves the account
 * menu and, because its page loads only when shown (web/DuckLoading), it never loads; Settings → Manage accounts (the
 * eye) brings it back. The dragged order becomes the account menu's order and Manage accounts' provider order
 * (provider/ProviderOrder).</p>
 *
 * <p><b>Main AI</b> (2026-12-11, owner): one kept provider that the assistant gesture and Share / "Ask AI" open
 * (MainActivity writes {@link DefaultAccounts#PREF_ASSISTANT} and {@link DefaultAccounts#PREF_SHARE}). The start screen
 * stays "where I left off" unless the user switched that off ({@link Choice#startOnMain}).</p>
 */
public final class FirstStart {

    /** Preference: true once the intro was finished (or skipped because the app was already in use). */
    public static final String PREF_DONE = "intro_done";

    /** What the intro page sent, checked. */
    public static final class Choice {
        /** Provider ids that keep their first account (never empty; duck.ai only if the user left it on). */
        public final Set<String> enabled;
        /** The provider order, or {@code null} if the page's order wasn't complete (then nothing is saved). */
        public final List<String> order;
        /** The main AI's provider id: always one of {@link #enabled}. */
        public final String main;
        /** true = the app always starts on the main AI; false (default) = where the user left off. */
        public final boolean startOnMain;

        Choice(Set<String> enabled, List<String> order, String main, boolean startOnMain) {
            this.enabled = Collections.unmodifiableSet(enabled);
            this.order = order;
            this.main = main;
            this.startOnMain = startOnMain;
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
     * Applies a checked choice to a freshly made account list: removes the accounts of providers switched off, hides
     * duck.ai if it was switched off, and puts the shown accounts into the dragged order.
     *
     * @return the main AI's account (never null: duck.ai if something is off)
     */
    public static Account apply(AccountStore store, Choice choice) {
        keepProviders(store, choice.enabled);
        if (!choice.enabled.contains(Providers.DUCK_ID)) {
            store.setVisible(Providers.DUCK_ID, false); // refused only if it is the last one, which parse rules out
        }
        if (choice.order != null) {
            List<String> ids = new ArrayList<>();
            List<Account> visible = store.visible();
            for (String providerId : choice.order) {
                for (Account a : visible) {
                    if (a.providerId.equals(providerId)) {
                        ids.add(a.id);
                    }
                }
            }
            store.reorder(ids); // all visible accounts, each once; refused (nothing changes) otherwise
        }
        for (Account a : store.visible()) {
            if (a.providerId.equals(choice.main)) {
                return a;
            }
        }
        return store.duck();
    }

    /**
     * Reads the page's answer {@code {"enabled":["claude",…],"order":["duck",…],"main":"claude","startOnMain":false}}.
     * An answer without {@code "main"} comes from the page before 2026-12-11, where duck.ai was always on: duck.ai is
     * then added to the enabled set.
     *
     * @return the checked choice (unknown ids dropped; never nothing enabled; main always enabled), or {@code null} if
     *         the text isn't that shape
     */
    public static Choice parse(String json) {
        if (json == null) {
            return null;
        }
        try {
            JSONObject root = new JSONObject(json);
            JSONArray list = root.getJSONArray("enabled");
            boolean oldPage = !root.has("main");
            Set<String> enabled = new HashSet<>();
            if (oldPage) {
                enabled.add(Providers.DUCK_ID);
            }
            for (int i = 0; i < list.length(); i++) {
                ProviderSpec p = Providers.find(list.optString(i, ""));
                if (p != null) {
                    enabled.add(p.id);
                }
            }
            if (enabled.isEmpty()) {
                enabled.add(Providers.DUCK_ID); // at least one account must stay in the menu (AccountStore R-ACC-6)
            }
            JSONArray orderJson = root.optJSONArray("order");
            List<String> order = orderJson == null ? null : ProviderOrder.parse(orderJson.toString());
            String main = root.optString("main", "");
            if (!enabled.contains(main)) {
                main = defaultMain(enabled, order);
            }
            return new Choice(enabled, order, main, root.optBoolean("startOnMain", false));
        } catch (Exception e) {
            return null;
        }
    }

    /** duck.ai if kept, else the first kept provider in the dragged order (or the built-in order). */
    private static String defaultMain(Set<String> enabled, List<String> order) {
        if (enabled.contains(Providers.DUCK_ID)) {
            return Providers.DUCK_ID;
        }
        if (order != null) {
            for (String id : order) {
                if (enabled.contains(id)) {
                    return id;
                }
            }
        }
        for (ProviderSpec p : Providers.ALL) {
            if (enabled.contains(p.id)) {
                return p.id;
            }
        }
        return Providers.DUCK_ID; // not reached: enabled is never empty
    }
}
