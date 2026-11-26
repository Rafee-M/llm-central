package org.llmcentral.app.backup;

import org.json.JSONArray;
import org.json.JSONObject;
import org.llmcentral.app.account.Account;
import org.llmcentral.app.account.AccountStore;
import org.llmcentral.app.account.DefaultAccounts;
import org.llmcentral.app.provider.ProviderOrder;
import org.llmcentral.app.provider.ProviderSpec;
import org.llmcentral.app.provider.Providers;
import org.llmcentral.app.scripts.UserScripts;
import org.llmcentral.app.theme.Palettes;
import org.llmcentral.app.theme.ThemeManager;
import org.llmcentral.app.web.DesktopMode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The setup file: what Settings → Backup → "Export setup" writes and "Import setup" reads (plan
 * {@code docs/superpowers/plans/2026-11-08-setup-export.md} §2–§3).
 *
 * <p><b>What it holds:</b> the accounts (names, providers, menu order, hidden or shown), the three default accounts,
 * which accounts use the desktop site, the provider order, every setting in {@link #SETTINGS} and the user scripts.
 * <b>Never</b> logins, cookies, chats or caches: a setup file can be shared without giving anyone your accounts.</p>
 *
 * <p><b>Why a table of settings:</b> {@link #SETTINGS} is the one place that says which settings travel, their
 * type and allowed values. Export writes the value in effect (the default if the setting was never changed), import
 * checks every value against the same line. A new setting = one new line here.</p>
 *
 * <p><b>Trust:</b> a file can come from anywhere (a friend, a download), so {@link #parse} checks every value and
 * drops what doesn't fit; the merge rules ({@link SetupMerge}) never trust ids or scripts from the file either.</p>
 *
 * <p>Plain Java (org.json only), tested by SetupFileTest.</p>
 */
public final class SetupFile {

    /** Marks our files; anything else is refused. */
    public static final String FORMAT = "llmcentral-setup";
    /**
     * The format version this app writes and reads. Raise it only for a change older apps can't read safely
     * (a renamed or re-meant field); new optional fields don't need it, older apps simply ignore them.
     */
    public static final int VERSION = 1;
    /** Larger files are refused before they're read (a real one is a few KB; user scripts make it bigger). */
    public static final int MAX_BYTES = 1024 * 1024;
    /**
     * Most accounts read from one file (9 providers; real setups have a handful). A file with thousands would otherwise
     * fill the account menu; the rest are skipped and counted.
     */
    static final int MAX_ACCOUNTS = 100;
    /** Longest text setting kept (the two prompt suffixes; Settings itself has no limit, so a generous one). */
    static final int MAX_TEXT = 10000;
    /** Account ids the app makes look like "chatgpt" or "chatgpt-3f9a1c2e"; anything else gets a new id. */
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    /** Kinds of setting value. */
    enum Kind { BOOL, INT, TEXT, CHOICE, PALETTE }

    /** One setting that travels in the file. */
    static final class Setting {
        final String key;
        final Kind kind;
        final Object fallback; // the app's default, used when the setting was never saved
        final int min;
        final int max;
        final List<String> choices;

        private Setting(String key, Kind kind, Object fallback, int min, int max, List<String> choices) {
            this.key = key;
            this.kind = kind;
            this.fallback = fallback;
            this.min = min;
            this.max = max;
            this.choices = choices;
        }
    }

    private static Setting bool(String key, boolean fallback) {
        return new Setting(key, Kind.BOOL, fallback, 0, 0, null);
    }

    private static Setting number(String key, int fallback, int min, int max) {
        return new Setting(key, Kind.INT, fallback, min, max, null);
    }

    private static Setting text(String key) {
        return new Setting(key, Kind.TEXT, "", 0, MAX_TEXT, null);
    }

    /**
     * Every setting in the file. The defaults must match the ones the app reads with ({@code getBoolean(key, …)} in
     * the class named in the comment); SetupFileTest checks the list has no duplicates.
     */
    static final List<Setting> SETTINGS = Collections.unmodifiableList(Arrays.asList(
            // Appearance (theme/ThemeManager, ui/BarPosition, web/ReduceMotion, text size in MainActivity)
            new Setting("theme_mode", Kind.CHOICE, ThemeManager.MODE_SYSTEM, 0, 0, ThemeManager.MODES),
            new Setting("theme_palette", Kind.PALETTE, Palettes.DEFAULT_ID, 0, 0, null),
            bool("material_you", true),
            bool("hide_status_bar", false),
            bool("top_bar_bottom", false),
            bool("switcher_reverse_bottom", true),
            bool("reduce_motion", true),
            number("text_zoom", 100, 50, 300),
            // Tabs and the account menu (MainActivity, web/TabLru 1–10)
            number("max_live_tabs", 3, 1, 10),
            bool("switcher_active_only", false),
            // Assistant & sharing, Behaviour (MainActivity getSettingsJson, web/PageZoom)
            bool("use_drawer_assistant", true),
            bool("use_drawer_shared", true),
            bool("trigger_voice_assistant", true),
            bool("continue_last_chat", false),
            bool("auto_focus_keyboard", false),
            bool("rtl_resolver", false),
            bool("prompt_on_launch", false),
            bool("pinch_zoom_page", false),
            bool("swipe_switch_accounts", true), // ui/BarSwipe
            text("ask_duck_suffix"),
            text("shared_doc_suffix"),
            // Data & tools (storage/OfflineChats, web/TrackerBlocking, web/ThirdPartyCookies)
            bool("offline_chats", false),
            bool("block_trackers", true),
            bool("third_party_cookies", false)));

    /** A setup read from a file: checked, but not yet merged with this phone's setup. */
    public static final class Setup {
        /** App version that wrote it and when (shown in the import dialog; may be null). */
        public final String appVersion;
        public final String exported;
        /** The accounts in menu order; an {@code id} of "" = not usable, a new one is made. Never null. */
        public final List<Account> accounts;
        /** "assistant"/"share"/"launch" → account id from the file ("" = launch: the account used last). */
        public final Map<String, String> defaults;
        /** Ids (from the file) of the accounts using the desktop site. */
        public final Set<String> desktop;
        /** Provider ids in the file's order (known ones only), or null if the file has none. */
        public final List<String> providerOrder;
        /** Checked settings, key → Boolean / Integer / String. Only keys of {@link #SETTINGS}. */
        public final Map<String, Object> settings;
        /** The user scripts, or null if the file has none (then this phone's scripts stay as they are). */
        public final JSONArray userScripts;
        /** How many values were dropped because they didn't fit (shown to the user). */
        public final int skipped;

        Setup(String appVersion, String exported, List<Account> accounts, Map<String, String> defaults,
              Set<String> desktop, List<String> providerOrder, Map<String, Object> settings, JSONArray userScripts,
              int skipped) {
            this.appVersion = appVersion;
            this.exported = exported;
            this.accounts = Collections.unmodifiableList(accounts);
            this.defaults = Collections.unmodifiableMap(defaults);
            this.desktop = Collections.unmodifiableSet(desktop);
            this.providerOrder = providerOrder == null ? null : Collections.unmodifiableList(providerOrder);
            this.settings = Collections.unmodifiableMap(settings);
            this.userScripts = userScripts;
            this.skipped = skipped;
        }
    }

    /** A file we can't use; the message is shown to the user as it is. */
    public static final class BadFile extends Exception {
        public BadFile(String message) {
            super(message);
        }
    }

    private SetupFile() {
    }

    // ------------------------------------------------------------------ export

    /**
     * Writes the setup file.
     *
     * @param prefs      everything in the app's preferences ({@code SharedPreferences.getAll()})
     * @param appVersion the app's version name, e.g. "1.0.0"
     * @param exported   the time as text, e.g. "2026-11-08T12:00:00Z"
     * @return the file's text (indented, so it is readable in a text editor)
     */
    public static String export(Map<String, ?> prefs, String appVersion, String exported) {
        try {
            AccountStore store = AccountStore.fromJson(string(prefs, AccountStore.PREF_KEY));
            JSONObject root = new JSONObject()
                    .put("format", FORMAT)
                    .put("version", VERSION)
                    .put("app", appVersion)
                    .put("exported", exported);
            JSONArray accounts = new JSONArray();
            for (Account a : store.all()) {
                accounts.put(new JSONObject().put("id", a.id).put("provider", a.providerId)
                        .put("name", a.name).put("visible", a.visible));
            }
            root.put("accounts", accounts);
            // The choices in effect, as Settings shows them (a removed account reads as duck.ai / "last used").
            String launch = DefaultAccounts.validChoice(store, string(prefs, DefaultAccounts.PREF_LAUNCH), true);
            root.put("defaults", new JSONObject()
                    .put("assistant", DefaultAccounts.resolve(store, string(prefs, DefaultAccounts.PREF_ASSISTANT)).id)
                    .put("share", DefaultAccounts.resolve(store, string(prefs, DefaultAccounts.PREF_SHARE)).id)
                    .put("launch", launch != null ? launch : DefaultAccounts.LAUNCH_LAST));
            JSONArray desktop = new JSONArray();
            for (String id : DesktopMode.ids(string(prefs, DesktopMode.PREF))) {
                if (store.find(id) != null) {
                    desktop.put(id);
                }
            }
            root.put("desktop", desktop);
            JSONArray order = new JSONArray();
            for (ProviderSpec p : ProviderOrder.ordered(string(prefs, ProviderOrder.PREF))) {
                order.put(p.id);
            }
            root.put("provider_order", order);
            JSONObject settings = new JSONObject();
            for (Setting s : SETTINGS) {
                Object saved = prefs.get(s.key);
                Object value = fits(s, saved, null) ? saved : s.fallback;
                settings.put(s.key, value);
            }
            root.put("settings", settings);
            // Only a list the user saved; never saved = the built-in example, which every install has anyway.
            String scripts = UserScripts.sanitize(string(prefs, UserScripts.PREF));
            if (scripts != null) {
                root.put("user_scripts", new JSONArray(scripts));
            }
            return root.toString(2);
        } catch (Exception e) {
            // org.json only throws for NaN numbers or a list that sanitize already checked: a bug, not user input.
            throw new IllegalStateException(e);
        }
    }

    // ------------------------------------------------------------------ import

    /**
     * Reads and checks a setup file. Values that don't fit are left out (counted in {@link Setup#skipped}), so a file
     * from a slightly different version still imports what it can.
     *
     * @param paletteIds the colour palettes this app has (from {@code palettes.json})
     * @throws BadFile if it isn't a setup file this app can read (the message says why, for the user)
     */
    public static Setup parse(String text, Set<String> paletteIds) throws BadFile {
        if (text == null || text.length() > MAX_BYTES) {
            throw new BadFile("This file is too large to be a setup file.");
        }
        JSONObject root;
        try {
            root = new JSONObject(text);
        } catch (Exception e) {
            throw new BadFile("This isn't an LLM Central setup file.");
        }
        if (!FORMAT.equals(root.opt("format"))) {
            throw new BadFile("This isn't an LLM Central setup file.");
        }
        Object version = root.opt("version");
        if (!(version instanceof Integer) || (Integer) version < 1) {
            throw new BadFile("This setup file is damaged (no version).");
        }
        if ((Integer) version > VERSION) {
            throw new BadFile("This setup file was made by a newer LLM Central. Update the app, then import it.");
        }
        JSONArray accountList = root.optJSONArray("accounts");
        if (accountList == null) {
            throw new BadFile("This setup file is damaged (no accounts).");
        }
        int skipped = 0;

        List<Account> accounts = new ArrayList<>();
        for (int i = 0; i < accountList.length(); i++) {
            JSONObject o = accountList.optJSONObject(i);
            ProviderSpec provider = o == null ? null : Providers.find(o.optString("provider", ""));
            if (provider == null || accounts.size() >= MAX_ACCOUNTS) {
                skipped++; // e.g. a provider a newer app has and this one doesn't
                continue;
            }
            String id = o.optString("id", "");
            String name = AccountStore.cleanName(o.optString("name", ""));
            Object visible = o.opt("visible");
            accounts.add(new Account(validId(id) ? id : "", provider.id,
                    name.isEmpty() ? provider.displayName : name, !(visible instanceof Boolean) || (Boolean) visible));
        }

        Map<String, String> defaults = new LinkedHashMap<>();
        JSONObject d = root.optJSONObject("defaults");
        if (d != null) {
            for (String purpose : new String[]{"assistant", "share", "launch"}) {
                Object id = d.opt(purpose);
                if (id instanceof String && (validId((String) id) || ("launch".equals(purpose) && "".equals(id)))) {
                    defaults.put(purpose, (String) id);
                } else if (id != null) {
                    skipped++;
                }
            }
        }

        Set<String> desktop = new LinkedHashSet<>();
        JSONArray desk = root.optJSONArray("desktop");
        if (desk != null) {
            for (int i = 0; i < desk.length(); i++) {
                Object id = desk.opt(i);
                if (id instanceof String && validId((String) id)) {
                    desktop.add((String) id);
                }
            }
        }

        List<String> providerOrder = null;
        JSONArray order = root.optJSONArray("provider_order");
        if (order != null) {
            Set<String> ids = new LinkedHashSet<>();
            for (int i = 0; i < order.length(); i++) {
                ProviderSpec p = Providers.find(order.optString(i, ""));
                if (p != null) {
                    ids.add(p.id);
                }
            }
            providerOrder = new ArrayList<>(ids);
        }

        Map<String, Object> settings = new LinkedHashMap<>();
        JSONObject s = root.optJSONObject("settings");
        if (s != null) {
            for (Setting setting : SETTINGS) {
                Object value = s.opt(setting.key);
                if (value == null) {
                    continue; // not in the file (an older version): this phone's value stays
                }
                if (setting.kind == Kind.INT && value instanceof Long) {
                    value = ((Long) value).intValue() == (Long) value ? ((Long) value).intValue() : value;
                }
                if (fits(setting, value, paletteIds)) {
                    settings.put(setting.key, value);
                } else {
                    skipped++;
                }
            }
        }

        JSONArray scripts = null;
        Object list = root.opt("user_scripts");
        if (list instanceof JSONArray) {
            scripts = new JSONArray();
            for (int i = 0; i < ((JSONArray) list).length(); i++) {
                Object item = ((JSONArray) list).opt(i);
                if (item instanceof JSONObject && ((JSONObject) item).opt("code") instanceof String) {
                    scripts.put(item);
                } else {
                    skipped++;
                }
            }
        } else if (list != null) {
            skipped++;
        }

        return new Setup(shortText(root.opt("app"), 20), shortText(root.opt("exported"), 40), accounts, defaults,
                desktop, providerOrder, settings, scripts, skipped);
    }

    // ------------------------------------------------------------------ helpers

    /** @return true if {@code value} is an acceptable value of the setting ({@code paletteIds} null = any text). */
    static boolean fits(Setting s, Object value, Set<String> paletteIds) {
        switch (s.kind) {
            case BOOL:
                return value instanceof Boolean;
            case INT:
                return value instanceof Integer && (Integer) value >= s.min && (Integer) value <= s.max;
            case TEXT:
                return value instanceof String && ((String) value).length() <= s.max;
            case CHOICE:
                return value instanceof String && s.choices.contains(value);
            case PALETTE:
                return value instanceof String && !((String) value).isEmpty() && ((String) value).length() <= 64
                        && (paletteIds == null || paletteIds.contains(value));
            default:
                return false;
        }
    }

    static boolean validId(String id) {
        return id != null && ID.matcher(id).matches();
    }

    private static String string(Map<String, ?> prefs, String key) {
        Object value = prefs.get(key);
        return value instanceof String ? (String) value : null;
    }

    private static String shortText(Object value, int max) {
        return value instanceof String && ((String) value).length() <= max ? (String) value : null;
    }
}
