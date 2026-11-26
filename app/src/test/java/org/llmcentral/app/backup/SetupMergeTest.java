package org.llmcentral.app.backup;

import org.json.JSONArray;
import org.junit.Test;
import org.llmcentral.app.account.Account;
import org.llmcentral.app.account.AccountStore;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Checks the import rules of {@link SetupMerge} (plan 2026-11-08-setup-export.md §3). Runs on the computer. */
public class SetupMergeTest {

    /** Numbered ids, so results are predictable: "claude-n1", "claude-n2", … */
    private static SetupMerge.IdMaker counter() {
        int[] n = {0};
        return provider -> provider + "-n" + (++n[0]);
    }

    private static String accounts(String... entries) {
        return "[" + String.join(",", entries) + "]";
    }

    private static String acct(String id, String provider, String name, boolean visible) {
        return "{\"id\":\"" + id + "\",\"provider\":\"" + provider + "\",\"name\":\"" + name + "\",\"visible\":" + visible + "}";
    }

    private static SetupFile.Setup setup(String accountsJson, String extra) throws Exception {
        return SetupFile.parse("{\"format\":\"llmcentral-setup\",\"version\":1,\"accounts\":" + accountsJson
                + (extra.isEmpty() ? "" : "," + extra) + "}", Collections.singleton("duck"));
    }

    private static AccountStore store(String accountsJson) {
        return AccountStore.fromJson("{\"v\":1,\"accounts\":" + accountsJson + "}");
    }

    private static String ids(AccountStore store) {
        StringBuilder sb = new StringBuilder();
        for (Account a : store.all()) {
            sb.append(sb.length() == 0 ? "" : ",").append(a.id).append(a.visible ? "" : "(hidden)");
        }
        return sb.toString();
    }

    private static AccountStore after(SetupMerge.Result r) {
        return AccountStore.fromJson((String) r.writes.get(AccountStore.PREF_KEY));
    }

    private static final String HERE = accounts(acct("duck", "duck", "duck.ai", true),
            acct("chatgpt", "chatgpt", "ChatGPT", true), acct("claude", "claude", "Work", true),
            acct("brave", "brave", "Brave Search", true));

    @Test
    public void addPutsNewAccountsAtTheEndWithNewIdsAndKeepsEveryAccountHere() throws Exception {
        SetupFile.Setup file = setup(accounts(
                acct("duck", "duck", "duck.ai", false),          // the same duck.ai: left as it is
                acct("claude", "claude", "work", true),           // same provider + same name (case ignored)
                acct("claude-9", "claude", "Personal", false),    // new, hidden in the file
                acct("brave-2", "brave", "Other", true),          // Brave has one account: it's the one here
                acct("chatgpt-7", "chatgpt", "Team", true)), "");
        SetupMerge.Result r = SetupMerge.plan(file, store(HERE), new HashMap<>(), null,
                SetupMerge.Mode.ADD, true, counter());
        assertEquals("duck,chatgpt,claude,brave,claude-n1(hidden),chatgpt-n2", ids(after(r)));
        assertTrue(r.removed.isEmpty());
        assertEquals("[Claude · Personal, ChatGPT · Team]", r.added.toString());
        assertEquals("[Claude · Work, Brave Search]", r.alreadyHere.toString());
        assertEquals(0, r.notAdded);
    }

    @Test
    public void addingTheSameFileTwiceAddsNothingTheSecondTime() throws Exception {
        SetupFile.Setup file = setup(accounts(acct("x", "claude", "Personal", true)), "");
        SetupMerge.Result first = SetupMerge.plan(file, store(HERE), new HashMap<>(), null,
                SetupMerge.Mode.ADD, true, counter());
        SetupMerge.Result second = SetupMerge.plan(file, after(first), new HashMap<>(), null,
                SetupMerge.Mode.ADD, true, counter());
        assertEquals(ids(after(first)), ids(after(second)));
        assertTrue(second.added.isEmpty());
    }

    @Test
    public void withoutProfileSupportNoSecondAccountOfASiteIsAdded() throws Exception {
        SetupFile.Setup file = setup(accounts(acct("x", "claude", "Personal", true),
                acct("y", "gemini", "Gemini", true)), "");
        SetupMerge.Result r = SetupMerge.plan(file, store(HERE), new HashMap<>(), null,
                SetupMerge.Mode.ADD, false, counter());
        assertEquals("duck,chatgpt,claude,brave,gemini-n1", ids(after(r))); // a first Gemini account is fine
        assertEquals(1, r.notAdded);
    }

    @Test
    public void replaceKeepsIdsOnlyForTheSameProviderAndRemovesTheRest() throws Exception {
        SetupFile.Setup file = setup(accounts(
                acct("claude", "claude", "Work", true),       // same id + provider: keeps its logins here
                acct("chatgpt", "gemini", "Odd", true),       // id of a ChatGPT account here: must get a new id
                acct("lumo-5", "lumo", "Lumo", false),        // new here: keeps the file's id
                acct("lumo-5", "deepseek", "Twice", true),    // id already used in the new list: new id
                acct("", "deepseek", "No id", true)), "");
        SetupMerge.Result r = SetupMerge.plan(file, store(HERE), new HashMap<>(), null,
                SetupMerge.Mode.REPLACE, true, counter());
        // duck.ai isn't in the file: AccountStore puts it back first, as for any saved list.
        assertEquals("duck,claude,gemini-n1,lumo-5(hidden),deepseek-n2,deepseek-n3", ids(after(r)));
        StringBuilder removed = new StringBuilder();
        for (Account a : r.removed) {
            removed.append(a.id).append(' ');
        }
        assertEquals("chatgpt brave ", removed.toString());
        assertEquals(5 - 1, r.added.size()); // every account but the kept "claude" is new on this phone
    }

    @Test
    public void replaceDropsASecondAccountOfAOneAccountProvider() throws Exception {
        SetupFile.Setup file = setup(accounts(acct("brave", "brave", "A", true), acct("brave-2", "brave", "B", true),
                acct("duck", "duck", "duck.ai", true), acct("duck2", "duck", "Again", true)), "");
        SetupMerge.Result r = SetupMerge.plan(file, store(HERE), new HashMap<>(), null,
                SetupMerge.Mode.REPLACE, true, counter());
        assertEquals("brave,duck", ids(after(r)));
        assertEquals(2, r.notAdded);
    }

    @Test
    public void defaultsAndDesktopFollowTheAccountsToTheirNewIds() throws Exception {
        String extra = "\"defaults\":{\"assistant\":\"c9\",\"share\":\"missing\",\"launch\":\"\"},"
                + "\"desktop\":[\"c9\",\"claude\"]";
        SetupFile.Setup file = setup(accounts(acct("c9", "claude", "Personal", true),
                acct("claude", "claude", "Work", true)), extra);
        Map<String, Object> prefs = new HashMap<>();
        prefs.put("desktop_accounts", "[\"chatgpt\"]");
        prefs.put("share_account", "chatgpt");

        SetupMerge.Result add = SetupMerge.plan(file, store(HERE), prefs, null, SetupMerge.Mode.ADD, true, counter());
        assertEquals("claude-n1", add.writes.get("assistant_account"));
        assertNull("a default whose account didn't arrive stays", add.writes.get("share_account"));
        assertEquals("", add.writes.get("launch_account"));
        // Add: this phone's choice stays; the file's choice only for the account it added ("claude" was already here).
        assertEquals("[\"chatgpt\",\"claude-n1\"]", add.writes.get("desktop_accounts"));

        SetupMerge.Result replace = SetupMerge.plan(file, store(HERE), prefs, null,
                SetupMerge.Mode.REPLACE, true, counter());
        assertEquals("c9", replace.writes.get("assistant_account"));
        assertEquals("[\"c9\",\"claude\"]", replace.writes.get("desktop_accounts")); // exactly the file's choice
    }

    @Test
    public void settingsAreOverwrittenAndTheTwoStartOptionsStayExclusive() throws Exception {
        SetupFile.Setup file = setup("[]", "\"settings\":{\"theme_mode\":\"dark\",\"prompt_on_launch\":true}");
        Map<String, Object> prefs = new HashMap<>();
        prefs.put("auto_focus_keyboard", true); // on here, not in the file
        SetupMerge.Result r = SetupMerge.plan(file, store(HERE), prefs, null, SetupMerge.Mode.ADD, true, counter());
        assertEquals("dark", r.writes.get("theme_mode"));
        assertEquals(false, r.writes.get("prompt_on_launch"));
        assertEquals(true, r.writes.get("intro_done"));
        assertFalse("settings missing from the file aren't written", r.writes.containsKey("block_trackers"));
    }

    @Test
    public void importedScriptsArriveSwitchedOffUnlessTheIdenticalOneIsOnHere() throws Exception {
        String local = "[{\"id\":\"a\",\"enabled\":true,\"code\":\"1\",\"match\":\"*\"},"
                + "{\"id\":\"b\",\"enabled\":true,\"code\":\"2\"}]";
        String extra = "\"user_scripts\":[{\"id\":\"a\",\"enabled\":true,\"code\":\"1\",\"match\":\"*\"},"
                + "{\"id\":\"b\",\"enabled\":true,\"code\":\"CHANGED\"},"
                + "{\"id\":\"c\",\"enabled\":true,\"code\":\"3\"},{\"id\":\"c\",\"code\":\"dup\"}]";
        SetupFile.Setup file = setup("[]", extra);

        SetupMerge.Result replace = SetupMerge.plan(file, store(HERE), new HashMap<>(), local,
                SetupMerge.Mode.REPLACE, true, counter());
        JSONArray list = new JSONArray((String) replace.writes.get("user_scripts"));
        assertEquals(3, list.length());
        assertTrue("identical and on here: stays on", list.getJSONObject(0).getBoolean("enabled"));
        assertFalse("changed code: off", list.getJSONObject(1).getBoolean("enabled"));
        assertFalse("new: off", list.getJSONObject(2).getBoolean("enabled"));
        assertEquals(2, replace.scriptsSwitchedOff);

        SetupMerge.Result add = SetupMerge.plan(file, store(HERE), new HashMap<>(), local,
                SetupMerge.Mode.ADD, true, counter());
        list = new JSONArray((String) add.writes.get("user_scripts"));
        assertEquals("a,b,c", list.getJSONObject(0).getString("id") + "," + list.getJSONObject(1).getString("id")
                + "," + list.getJSONObject(2).getString("id"));
        assertEquals("2", list.getJSONObject(1).getString("code")); // Add leaves this phone's scripts as they are
        assertFalse(list.getJSONObject(2).getBoolean("enabled"));
        assertEquals(1, add.scriptsImported);
    }

    @Test
    public void aLocalScriptSwitchedOnOnlyAsTextDoesNotKeepAnImportedCopyOn() throws Exception {
        // UserScripts.shouldRun runs a script only for the boolean true; "true" as text is off today and must stay off.
        String local = "[{\"id\":\"a\",\"enabled\":\"true\",\"code\":\"1\"}]";
        SetupFile.Setup file = setup("[]", "\"user_scripts\":[{\"id\":\"a\",\"enabled\":true,\"code\":\"1\"}]");
        SetupMerge.Result r = SetupMerge.plan(file, store(HERE), new HashMap<>(), local,
                SetupMerge.Mode.REPLACE, true, counter());
        assertFalse(new JSONArray((String) r.writes.get("user_scripts")).getJSONObject(0).getBoolean("enabled"));
    }

    @Test
    public void noScriptsInTheFileLeavesThisPhonesScripts() throws Exception {
        SetupMerge.Result r = SetupMerge.plan(setup("[]", ""), store(HERE), new HashMap<>(), "[]",
                SetupMerge.Mode.REPLACE, true, counter());
        assertFalse(r.writes.containsKey("user_scripts"));
    }

    @Test
    public void providerOrderIsTheFilesOrderThenTheProvidersItDoesntName() throws Exception {
        SetupMerge.Result r = SetupMerge.plan(setup("[]", "\"provider_order\":[\"lumo\",\"claude\"]"), store(HERE),
                new HashMap<>(), null, SetupMerge.Mode.ADD, true, counter());
        JSONArray order = new JSONArray((String) r.writes.get("provider_order"));
        assertEquals("lumo", order.getString(0));
        assertEquals("claude", order.getString(1));
        assertEquals(9, order.length());
    }

    @Test
    public void addGivesLoginsOnlyToAccountsItAdds() throws Exception {
        // "Work" is already here (a duplicate): it keeps its own logins. duck.ai is never "added" either.
        SetupFile.Setup file = setup(accounts(acct("duck", "duck", "duck.ai", true),
                acct("claude", "claude", "work", true), acct("claude-2", "claude", "Personal", true)), "");
        SetupMerge.Result r = SetupMerge.plan(file, store(HERE), new HashMap<>(), null, SetupMerge.Mode.ADD, true,
                counter());
        assertEquals("{claude-2=claude-n1}", r.loginTargets.toString());
    }

    @Test
    public void replaceGivesLoginsToEveryAccountOfTheNewList() throws Exception {
        // "chatgpt" in the file is a Claude account: the id belongs to ChatGPT here, so it gets a new container.
        SetupFile.Setup file = setup(accounts(acct("duck", "duck", "duck.ai", true),
                acct("claude", "claude", "Work", true), acct("chatgpt", "claude", "Other", true)), "");
        SetupMerge.Result r = SetupMerge.plan(file, store(HERE), new HashMap<>(), null, SetupMerge.Mode.REPLACE, true,
                counter());
        assertEquals("{duck=duck, claude=claude, chatgpt=claude-n1}", r.loginTargets.toString());
        for (String localId : r.loginTargets.values()) {
            assertTrue(localId, after(r).find(localId) != null);
        }
    }
}
