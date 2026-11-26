package org.llmcentral.app.backup;

import org.json.JSONArray;
import org.json.JSONObject;
import org.llmcentral.app.account.Account;
import org.llmcentral.app.account.AccountStore;
import org.llmcentral.app.account.DefaultAccounts;
import org.llmcentral.app.account.FirstStart;
import org.llmcentral.app.provider.ProviderOrder;
import org.llmcentral.app.provider.ProviderSpec;
import org.llmcentral.app.provider.Providers;
import org.llmcentral.app.scripts.UserScripts;
import org.llmcentral.app.web.DesktopMode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Works out what importing a setup file changes on this phone (plan {@code 2026-11-08-setup-export.md} §3). It only
 * <i>computes</i>: the result lists the settings to write and the accounts to remove, and the app applies it
 * ({@code backup/SetupBackup}). Computing first lets the second prompt say exactly what will happen.
 *
 * <p><b>The two choices for accounts</b> (asked in the first prompt):</p>
 * <ul>
 *   <li>{@link Mode#ADD} "Add to my accounts": accounts already here stay as they are. Each account from the file goes
 *       to the end of the menu with a new id (so a new, empty container), unless this phone already has an account
 *       of that provider with the same name (letter case ignored): then it's the same account and isn't added again.
 *       Importing the same file twice therefore adds nothing the second time.</li>
 *   <li>{@link Mode#REPLACE} "Replace my accounts": the list becomes the file's list. An account keeps the file's id
 *       (and with it its logins on this phone) only if that id is free and, if it exists here, belongs to the same
 *       provider: an id must never point one site's account at another site's container. Accounts that are no longer
 *       in the list are removed, with their logins.</li>
 * </ul>
 *
 * <p>Settings are always overwritten; user scripts follow the accounts' choice and arrive <b>switched off</b> unless
 * this phone already has the identical script switched on (a script runs inside your logged-in sites, so a file must
 * never switch one on by itself).</p>
 *
 * <p>Plain Java, tested by SetupMergeTest.</p>
 */
public final class SetupMerge {

    /** What happens to the accounts (and user scripts). */
    public enum Mode { ADD, REPLACE }

    /** Makes new account ids ({@link AccountStore#newId} in the app; fixed ids in tests). */
    public interface IdMaker {
        String newId(String providerId);
    }

    /** What an import will do. */
    public static final class Result {
        /** Preference key → value (Boolean, Integer or String) to write, including the new account list. */
        public final Map<String, Object> writes;
        /** Accounts of this phone that are removed (Replace): close their tabs and delete their data. */
        public final List<Account> removed;
        /** Shown in the second prompt: accounts added ("ChatGPT · Work"), and ones already here (Add). */
        public final List<String> added;
        public final List<String> alreadyHere;
        /** Accounts from the file that can't be added (one-account provider, or no WebView profile support). */
        public final int notAdded;
        /** User scripts in the new list that came from the file, and how many of them were switched on there. */
        public final int scriptsImported;
        public final int scriptsSwitchedOff;
        /**
         * For a file that also holds logins (backup/LoginFile): account id in the file → the account on this phone
         * that gets that account's logins. Add: only accounts the import adds (an account already here keeps its
         * own logins). Replace: every account of the new list.
         */
        public final Map<String, String> loginTargets;

        Result(Map<String, Object> writes, List<Account> removed, List<String> added, List<String> alreadyHere,
               int notAdded, int scriptsImported, int scriptsSwitchedOff, Map<String, String> loginTargets) {
            this.writes = Collections.unmodifiableMap(writes);
            this.removed = Collections.unmodifiableList(removed);
            this.added = Collections.unmodifiableList(added);
            this.alreadyHere = Collections.unmodifiableList(alreadyHere);
            this.notAdded = notAdded;
            this.scriptsImported = scriptsImported;
            this.scriptsSwitchedOff = scriptsSwitchedOff;
            this.loginTargets = Collections.unmodifiableMap(loginTargets);
        }
    }

    private SetupMerge() {
    }

    /**
     * @param setup             the checked file ({@link SetupFile#parse})
     * @param current           this phone's accounts (not changed)
     * @param prefs             this phone's preferences ({@code getAll()}; not changed)
     * @param localScripts      this phone's user-script list as JSON (the built-in example if never saved), or null
     * @param profilesSupported web/Profiles.isSupported(): several accounts of one site need WebView profiles
     */
    public static Result plan(SetupFile.Setup setup, AccountStore current, Map<String, ?> prefs, String localScripts,
                              Mode mode, boolean profilesSupported, IdMaker ids) {
        Map<String, String> idMap = new HashMap<>(); // id in the file → id on this phone
        Set<String> addedIds = new HashSet<>();
        Map<String, String> loginTargets = new LinkedHashMap<>(); // see Result.loginTargets
        List<String> added = new ArrayList<>();
        List<String> alreadyHere = new ArrayList<>();
        int notAdded = 0;
        AccountStore result;

        if (mode == Mode.ADD) {
            result = AccountStore.fromJson(current.toJson()); // a copy to work on
            for (Account a : setup.accounts) {
                ProviderSpec provider = Providers.find(a.providerId);
                Account same = provider.isDuck() ? result.duck() : sameName(result, provider, a.name);
                if (same == null && !result.canAdd(provider, profilesSupported) && !provider.multiAccount) {
                    same = result.ofProvider(provider.id).get(0); // one-account provider (Brave): it's that one
                }
                if (same != null) {
                    map(idMap, a.id, same.id);
                    if (!addedIds.contains(same.id) && !provider.isDuck()) {
                        alreadyHere.add(label(provider, same.name));
                    }
                    continue;
                }
                if (!result.canAdd(provider, profilesSupported)) {
                    notAdded++; // a second account of one site without WebView profile support
                    continue;
                }
                Account made = result.add(provider.id, a.name, ids.newId(provider.id));
                if (made == null) {
                    notAdded++;
                    continue;
                }
                if (!a.visible) {
                    result.setVisible(made.id, false);
                }
                map(idMap, a.id, made.id);
                map(loginTargets, a.id, made.id);
                addedIds.add(made.id);
                added.add(label(provider, made.name));
            }
        } else {
            List<Account> list = new ArrayList<>();
            Set<String> used = new HashSet<>();
            Set<String> providersInList = new HashSet<>();
            for (Account a : setup.accounts) {
                ProviderSpec provider = Providers.find(a.providerId);
                boolean taken = providersInList.contains(provider.id);
                if (taken && (provider.isDuck() || !provider.multiAccount || !profilesSupported)) {
                    notAdded++; // a second duck.ai/Brave, or a second account without profile support
                    continue;
                }
                String id;
                if (provider.isDuck()) {
                    id = Providers.DUCK_ID;
                } else {
                    Account here = a.id.isEmpty() ? null : current.find(a.id);
                    boolean keep = !a.id.isEmpty() && !Providers.DUCK_ID.equals(a.id) && !used.contains(a.id)
                            && (here == null || here.providerId.equals(provider.id));
                    id = keep ? a.id : ids.newId(provider.id);
                }
                list.add(new Account(id, provider.id, a.name, a.visible));
                used.add(id);
                providersInList.add(provider.id);
                map(idMap, a.id, id);
                map(loginTargets, a.id, id);
                if (current.find(id) == null) {
                    added.add(label(provider, a.name));
                }
            }
            // AccountStore applies its rules (duck.ai always there, at least one shown) exactly as for a saved list.
            result = AccountStore.fromJson(toJson(list));
        }

        Map<String, Object> writes = new LinkedHashMap<>();
        writes.put(AccountStore.PREF_KEY, result.toJson());
        List<Account> removed = new ArrayList<>();
        for (Account a : current.all()) {
            if (result.find(a.id) == null) {
                removed.add(a); // only in Replace: Add never removes
            }
        }

        // Settings: all overwritten. "Focus the keyboard" and "Prompt on launch" exclude each other, as in Settings.
        writes.putAll(setup.settings);
        boolean autoFocus = Boolean.TRUE.equals(setup.settings.containsKey("auto_focus_keyboard")
                ? setup.settings.get("auto_focus_keyboard") : prefs.get("auto_focus_keyboard"));
        if (autoFocus && Boolean.TRUE.equals(writes.get("prompt_on_launch") != null
                ? writes.get("prompt_on_launch") : prefs.get("prompt_on_launch"))) {
            writes.put("prompt_on_launch", false);
        }

        // Default accounts, through the id map; one whose account didn't arrive stays as it is.
        String[][] purposes = {{"assistant", DefaultAccounts.PREF_ASSISTANT}, {"share", DefaultAccounts.PREF_SHARE},
                {"launch", DefaultAccounts.PREF_LAUNCH}};
        for (String[] p : purposes) {
            String fileId = setup.defaults.get(p[0]);
            if (fileId == null) {
                continue;
            }
            if (fileId.isEmpty()) {
                writes.put(p[1], DefaultAccounts.LAUNCH_LAST); // only "launch" can be "" (SetupFile.parse)
                continue;
            }
            String localId = idMap.get(fileId);
            if (localId != null && result.find(localId) != null) {
                writes.put(p[1], localId);
            }
        }

        // Desktop site: Replace = exactly the file's choice; Add = this phone's choice + the file's for added accounts.
        Set<String> desktop = new LinkedHashSet<>();
        if (mode == Mode.ADD) {
            Object saved = prefs.get(DesktopMode.PREF);
            desktop.addAll(DesktopMode.ids(saved instanceof String ? (String) saved : null));
        }
        for (String fileId : setup.desktop) {
            String localId = idMap.get(fileId);
            if (localId != null && (mode == Mode.REPLACE || addedIds.contains(localId))) {
                desktop.add(localId);
            }
        }
        desktop.retainAll(ids(result));
        writes.put(DesktopMode.PREF, new JSONArray(desktop).toString());

        if (setup.providerOrder != null) {
            List<String> order = new ArrayList<>();
            for (ProviderSpec p : ProviderOrder.ordered(new JSONArray(setup.providerOrder).toString())) {
                order.add(p.id); // the file's order, then providers it doesn't know
            }
            writes.put(ProviderOrder.PREF, ProviderOrder.toJson(order));
        }

        int scriptsImported = 0;
        int scriptsOff = 0;
        if (setup.userScripts != null) {
            JSONArray local = parseList(localScripts);
            Map<String, JSONObject> localByKey = new HashMap<>();
            for (int i = 0; i < local.length(); i++) {
                JSONObject s = local.optJSONObject(i);
                if (s != null) {
                    localByKey.put(key(s), s);
                }
            }
            JSONArray merged = mode == Mode.ADD ? local : new JSONArray();
            Set<String> inList = new HashSet<>();
            if (mode == Mode.ADD) {
                inList.addAll(localByKey.keySet());
            }
            for (int i = 0; i < setup.userScripts.length(); i++) {
                JSONObject fromFile = setup.userScripts.optJSONObject(i);
                String k = key(fromFile);
                if (!inList.add(k)) {
                    continue; // Add: already here (left as it is); either mode: listed twice in the file
                }
                JSONObject copy = copy(fromFile);
                JSONObject here = localByKey.get(k);
                boolean stayOn = here != null && Boolean.TRUE.equals(here.opt("enabled")) // only real true runs (UserScripts)
                        && same(here, fromFile, "code") && same(here, fromFile, "match");
                if (Boolean.TRUE.equals(fromFile.opt("enabled")) && !stayOn) {
                    scriptsOff++;
                }
                put(copy, "enabled", stayOn);
                merged.put(copy);
                scriptsImported++;
            }
            writes.put(UserScripts.PREF, merged.toString());
        }

        writes.put(FirstStart.PREF_DONE, true); // an imported setup is a set-up app: no intro
        return new Result(writes, removed, added, alreadyHere, notAdded, scriptsImported, scriptsOff,
                loginTargets);
    }

    // ------------------------------------------------------------------ helpers

    /** "ChatGPT · Work", or just "ChatGPT" when the account carries the provider's name. */
    static String label(ProviderSpec provider, String name) {
        return name.equals(provider.displayName) ? name : provider.displayName + " · " + name;
    }

    private static Account sameName(AccountStore store, ProviderSpec provider, String name) {
        String wanted = name.toLowerCase(Locale.ROOT);
        for (Account a : store.ofProvider(provider.id)) {
            if (a.name.toLowerCase(Locale.ROOT).equals(wanted)) {
                return a;
            }
        }
        return null;
    }

    private static void map(Map<String, String> idMap, String fileId, String localId) {
        if (!fileId.isEmpty() && !idMap.containsKey(fileId)) {
            idMap.put(fileId, localId);
        }
    }

    private static Set<String> ids(AccountStore store) {
        Set<String> result = new HashSet<>();
        for (Account a : store.all()) {
            result.add(a.id);
        }
        return result;
    }

    /** The same JSON shape AccountStore saves. */
    private static String toJson(List<Account> list) {
        JSONArray array = new JSONArray();
        for (Account a : list) {
            JSONObject o = new JSONObject();
            put(o, "id", a.id);
            put(o, "provider", a.providerId);
            put(o, "name", a.name);
            put(o, "visible", a.visible);
            array.put(o);
        }
        JSONObject root = new JSONObject();
        put(root, "v", 1);
        put(root, "accounts", array);
        return root.toString();
    }

    /** A script's identity: its id, or (no id) its code, so the same script isn't added twice. */
    private static String key(JSONObject script) {
        String id = script.optString("id", "");
        return id.isEmpty() ? "code:" + script.optString("code", "") : "id:" + id;
    }

    private static boolean same(JSONObject a, JSONObject b, String field) {
        Object x = a.opt(field);
        Object y = b.opt(field);
        return x == null ? y == null : x.equals(y);
    }

    private static JSONArray parseList(String json) {
        String clean = UserScripts.sanitize(json);
        try {
            return clean == null ? new JSONArray() : new JSONArray(clean);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private static JSONObject copy(JSONObject o) {
        try {
            return new JSONObject(o.toString());
        } catch (Exception e) {
            return new JSONObject(); // can't happen: o came from parsed JSON
        }
    }

    /** {@code JSONObject.put} without the checked exception (it only throws for NaN numbers or a null key). */
    private static void put(JSONObject o, String key, Object value) {
        try {
            o.put(key, value);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
