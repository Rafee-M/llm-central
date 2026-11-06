package org.llmcentral.app.account;

import android.content.SharedPreferences;
import android.util.Log;
import android.webkit.JavascriptInterface;

import org.json.JSONArray;
import org.json.JSONObject;
import org.llmcentral.app.provider.ProviderOrder;
import org.llmcentral.app.provider.ProviderSpec;
import org.llmcentral.app.provider.Providers;
import org.llmcentral.app.theme.Scheme;
import org.llmcentral.app.web.Profiles;

import java.util.ArrayList;
import java.util.List;

/**
 * What the Settings page's "Accounts" screens can ask the app to do (PROJECT.md R-ACC-4): list,
 * add, rename, re-order (the switcher menu's order), show/hide in the menu, open, sign out and remove accounts. It also stores
 * which account the assistant, sharing and the app start open ({@link DefaultAccounts}, R-AST).
 *
 * <p><b>How a web page talks to Java:</b> MainActivity adds this object to the settings WebView with
 * {@code addJavascriptInterface(bridge, "AndroidAccounts")}. The page's JavaScript can then call
 * {@code AndroidAccounts.rename("chatgpt-2", "Work")}; only methods marked
 * {@link JavascriptInterface} are reachable. The settings page is a local file of the app, never a
 * website (see DialogWebViewClient), but every value from it is still checked here.
 * Docs: https://developer.android.com/develop/ui/views/layout/webapps/webview#BindingJavaScript</p>
 *
 * <p><b>Threads:</b> these methods run on a background thread ("JavaBridge"). The account list is
 * thread-safe ({@link AccountStore} is synchronized); anything touching the screen or WebViews is
 * sent to the main thread with {@link Host#runOnUiThread}.</p>
 *
 * <p>Every method that changes something returns the updated list (same JSON as
 * {@link #getAccountsJson()}), so the page can redraw at once. On a refused request it contains an
 * {@code "error"} text to show.</p>
 */
public final class AccountsBridge {

    private static final String TAG = "AccountsBridge";

    /** What the bridge needs from the screen that shows the settings (implemented by MainActivity). */
    public interface Host {
        AccountStore accounts();

        SharedPreferences prefs();

        /** The account currently on screen. */
        Account currentAccount();

        void runOnUiThread(Runnable action);

        /** Main thread: the list changed and was saved → refresh tabs and top bar. */
        void onAccountsChanged();

        /** Main thread: close (destroy) the account's tab, so its data can be wiped. */
        void closeAccountTab(String accountId);

        /** Main thread: close the settings and show this account. */
        void openAccount(Account account);
    }

    private final Host host;

    public AccountsBridge(Host host) {
        this.host = host;
    }

    /**
     * @return {@code {"multiAccount":true, "current":"chatgpt",
     *         "defaults":{"assistant":"duck","share":"duck","launch":""}, "order":["duck",…],
     *         "providers":[{"id","name","badge","color","canAdd","single","accounts":[{"id","name","visible"}]}]}}
     *         Default accounts that no longer exist are reported as duck.ai ("launch": as "").
     */
    @JavascriptInterface
    public String getAccountsJson() {
        return json(null);
    }

    /** Adds an account (empty name → "ChatGPT 2" …). Several per provider need WebView profiles. */
    @JavascriptInterface
    public String addAccount(String providerId, String name) {
        AccountStore store = host.accounts();
        ProviderSpec provider = Providers.find(providerId);
        if (provider == null || provider.isDuck()) {
            return json("This provider can't have more accounts.");
        }
        if (!store.canAdd(provider, Profiles.isSupported())) {
            return json(!provider.multiAccount ? provider.displayName + " has one account."
                    : "Several accounts need a newer \"Android System WebView\". Update it from the Play Store.");
        }
        Account added = store.add(provider.id, name, AccountStore.newId(provider.id));
        if (added == null) {
            return json("Couldn't add the account.");
        }
        saveAndRefresh(store);
        return json(null);
    }

    @JavascriptInterface
    public String renameAccount(String id, String name) {
        AccountStore store = host.accounts();
        if (!store.rename(id, name)) {
            return json("Please enter a name.");
        }
        saveAndRefresh(store);
        return json(null);
    }

    /**
     * Settings → Re-order accounts: the new menu order after a drag (R-ACC-4).
     *
     * @param idsJson a JSON list of every visible account's id, in the new order
     */
    @JavascriptInterface
    public String reorderAccounts(String idsJson) {
        AccountStore store = host.accounts();
        List<String> ids = new ArrayList<>();
        try {
            JSONArray list = new JSONArray(idsJson);
            for (int i = 0; i < list.length(); i++) {
                ids.add(list.getString(i));
            }
        } catch (Exception e) {
            return json("The new order couldn't be saved.");
        }
        if (!store.reorder(ids)) {
            // The list changed meanwhile (e.g. in the other screen): the page redraws the real order.
            return json("The accounts changed. Please try again.");
        }
        saveAndRefresh(store);
        return json(null);
    }

    /** Shows or hides an account in the switcher menu; the last visible one can't be hidden (R-ACC-6). */
    /**
     * Manage accounts → a provider dragged to a new place (owner, 2026-11-06). Only the order providers are listed in
     * there (and in the intro); accounts and the account menu are not affected. Refused unless it names every
     * provider exactly once.
     */
    @JavascriptInterface
    public String reorderProviders(String idsJson) {
        List<String> ids = ProviderOrder.parse(idsJson);
        if (ids == null) {
            return json("Couldn't save the order.");
        }
        host.prefs().edit().putString(ProviderOrder.PREF, ProviderOrder.toJson(ids)).apply();
        return json(null);
    }

    @JavascriptInterface
    public String setAccountVisible(String id, boolean visible) {
        AccountStore store = host.accounts();
        if (!store.setVisible(id, visible)) {
            return json("At least one account must stay in the menu.");
        }
        saveAndRefresh(store);
        return json(null);
    }

    /**
     * Saves which account opens for the assistant gesture, for Share / "Ask AI", or at app start.
     *
     * @param purpose "assistant", "share" or "launch"
     * @param id      an existing account id; for "launch" also "" = the account used last time
     */
    @JavascriptInterface
    public String setDefaultAccount(String purpose, String id) {
        String key = prefKeyFor(purpose);
        String valid = key == null ? null
                : DefaultAccounts.validChoice(host.accounts(), id, DefaultAccounts.PREF_LAUNCH.equals(key));
        if (valid == null) {
            return json("That account can't be chosen.");
        }
        host.prefs().edit().putString(key, valid).apply();
        return json(null);
    }

    /** Closes the settings and switches to the account. */
    @JavascriptInterface
    public void openAccount(String id) {
        Account account = host.accounts().find(id);
        if (account != null) {
            host.runOnUiThread(() -> host.openAccount(account));
        }
    }

    /**
     * Signs out: closes the account's tab and deletes its cookies and site data (its container is
     * emptied, see web/Profiles). The account stays in the list. duck.ai has no login.
     */
    @JavascriptInterface
    public String signOutAccount(String id) {
        Account account = host.accounts().find(id);
        if (account == null || account.isDuck() || !Profiles.isSupported()) {
            return json("This account can't be signed out here.");
        }
        // The other screen (main / assistant drawer) closes its tab of this account when it comes back (SignOuts).
        SharedPreferences prefs = host.prefs();
        prefs.edit().putString(SignOuts.PREF,
                SignOuts.record(prefs.getString(SignOuts.PREF, null), account.id, System.currentTimeMillis())).apply();
        host.runOnUiThread(() -> {
            host.closeAccountTab(account.id);
            Profiles.forget(account);
        });
        return json(null);
    }

    /** Removes the account and deletes all its data (R-SEC-6). duck.ai can't be removed. */
    @JavascriptInterface
    public String removeAccount(String id) {
        AccountStore store = host.accounts();
        Account removed = store.remove(id);
        if (removed == null) {
            return json("This account can't be removed.");
        }
        store.save(host.prefs());
        host.runOnUiThread(() -> {
            host.closeAccountTab(removed.id);
            Profiles.forget(removed);
            host.onAccountsChanged();
        });
        return json(null);
    }

    private static String prefKeyFor(String purpose) {
        if ("assistant".equals(purpose)) {
            return DefaultAccounts.PREF_ASSISTANT;
        }
        if ("share".equals(purpose)) {
            return DefaultAccounts.PREF_SHARE;
        }
        if ("launch".equals(purpose)) {
            return DefaultAccounts.PREF_LAUNCH;
        }
        return null;
    }

    private void saveAndRefresh(AccountStore store) {
        store.save(host.prefs());
        host.runOnUiThread(host::onAccountsChanged);
    }

    /** The saved launch choice, or "" (last used) if it names an account that was removed. */
    private static String launchChoice(AccountStore store, String saved) {
        String valid = DefaultAccounts.validChoice(store, saved, true);
        return valid != null ? valid : DefaultAccounts.LAUNCH_LAST;
    }

    private String json(String error) {
        AccountStore store = host.accounts();
        try {
            JSONObject root = new JSONObject();
            root.put("multiAccount", Profiles.isSupported());
            Account current = host.currentAccount();
            root.put("current", current != null ? current.id : Providers.DUCK_ID);
            SharedPreferences prefs = host.prefs();
            root.put("defaults", new JSONObject()
                    .put("assistant", DefaultAccounts.resolve(store,
                            prefs.getString(DefaultAccounts.PREF_ASSISTANT, null)).id)
                    .put("share", DefaultAccounts.resolve(store,
                            prefs.getString(DefaultAccounts.PREF_SHARE, null)).id)
                    .put("launch", launchChoice(store, prefs.getString(DefaultAccounts.PREF_LAUNCH, ""))));
            // The switcher menu's order: the visible accounts' ids (Settings → Re-order accounts).
            JSONArray order = new JSONArray();
            for (Account a : store.visible()) {
                order.put(a.id);
            }
            root.put("order", order);
            JSONArray providers = new JSONArray();
            // In the user's provider order (Manage accounts drag handles, intro; provider/ProviderOrder).
            for (ProviderSpec provider : ProviderOrder.ordered(prefs.getString(ProviderOrder.PREF, null))) {
                JSONArray list = new JSONArray();
                for (Account a : store.ofProvider(provider.id)) {
                    list.put(new JSONObject().put("id", a.id).put("name", a.name).put("visible", a.visible));
                }
                providers.put(new JSONObject()
                        .put("id", provider.id)
                        .put("name", provider.displayName)
                        .put("badge", provider.badgeText)
                        .put("color", Scheme.hex(provider.badgeColor))
                        .put("canAdd", store.canAdd(provider, Profiles.isSupported()))
                        .put("single", !provider.multiAccount)
                        .put("accounts", list));
            }
            root.put("providers", providers);
            if (error != null) {
                root.put("error", error);
            }
            return root.toString();
        } catch (Exception e) {
            Log.e(TAG, "Couldn't build the accounts JSON", e);
            return "{\"providers\":[]}";
        }
    }
}
