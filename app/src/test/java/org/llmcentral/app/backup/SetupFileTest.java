package org.llmcentral.app.backup;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.llmcentral.app.account.Account;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Checks the setup file format of {@link SetupFile}: what export writes and what import accepts. Runs on the computer. */
public class SetupFileTest {

    private static final Set<String> PALETTES = new HashSet<>(Arrays.asList("duck", "green"));

    private static String ids(Iterable<Account> accounts) {
        StringBuilder sb = new StringBuilder();
        for (Account a : accounts) {
            sb.append(sb.length() == 0 ? "" : ",").append(a.id);
        }
        return sb.toString();
    }

    private static String file(String settingsJson, String accountsJson) {
        return "{\"format\":\"llmcentral-setup\",\"version\":1,\"accounts\":" + accountsJson
                + ",\"settings\":" + settingsJson + "}";
    }

    @Test
    public void settingsTableHasNoDuplicatesAndEachDefaultIsAllowed() {
        Set<String> keys = new HashSet<>();
        for (SetupFile.Setting s : SetupFile.SETTINGS) {
            assertTrue("listed twice: " + s.key, keys.add(s.key));
            assertTrue("default doesn't fit: " + s.key, SetupFile.fits(s, s.fallback, PALETTES));
        }
    }

    @Test
    public void freshInstallExportsTheDefaultsAndReadsBack() throws Exception {
        String text = SetupFile.export(new HashMap<>(), "1.0.0", "2026-11-08T12:00:00Z");
        SetupFile.Setup setup = SetupFile.parse(text, PALETTES);
        assertEquals("duck,chatgpt,claude,deepseek,zai,gemini,venice,lumo,brave", ids(setup.accounts));
        assertEquals(SetupFile.SETTINGS.size(), setup.settings.size()); // every setting, with its default
        assertEquals(true, setup.settings.get("block_trackers"));
        assertEquals(3, setup.settings.get("max_live_tabs"));
        assertEquals("system", setup.settings.get("theme_mode"));
        assertEquals("duck", setup.defaults.get("assistant"));
        assertEquals("", setup.defaults.get("launch")); // "the account used last"
        assertNull("never-saved scripts are not exported", setup.userScripts);
        assertEquals("1.0.0", setup.appVersion);
        assertEquals(0, setup.skipped);
    }

    @Test
    public void roundTripKeepsAccountsOrderDefaultsDesktopScriptsAndSettings() throws Exception {
        Map<String, Object> prefs = new HashMap<>();
        prefs.put("accounts", "{\"v\":1,\"accounts\":["
                + "{\"id\":\"claude-1\",\"provider\":\"claude\",\"name\":\"Work\",\"visible\":true},"
                + "{\"id\":\"duck\",\"provider\":\"duck\",\"name\":\"duck.ai\",\"visible\":true},"
                + "{\"id\":\"chatgpt\",\"provider\":\"chatgpt\",\"name\":\"ChatGPT\",\"visible\":false}]}");
        prefs.put("assistant_account", "claude-1");
        prefs.put("share_account", "gone-account"); // removed account: exported as duck.ai, as Settings shows it
        prefs.put("launch_account", "chatgpt");
        prefs.put("desktop_accounts", "[\"claude-1\",\"gone-account\"]");
        prefs.put("provider_order", "[\"lumo\",\"duck\"]");
        prefs.put("theme_mode", "oled");
        prefs.put("theme_palette", "green");
        prefs.put("text_zoom", 130);
        prefs.put("block_trackers", false);
        prefs.put("ask_duck_suffix", "Explain like I'm 5");
        prefs.put("user_scripts", "[{\"id\":\"s1\",\"name\":\"Mine\",\"enabled\":true,\"code\":\"1\"}]");

        SetupFile.Setup setup = SetupFile.parse(SetupFile.export(prefs, "1.0.0", "t"), PALETTES);
        assertEquals("claude-1,duck,chatgpt", ids(setup.accounts));
        assertEquals("Work", setup.accounts.get(0).name);
        assertFalse(setup.accounts.get(2).visible);
        assertEquals("claude-1", setup.defaults.get("assistant"));
        assertEquals("duck", setup.defaults.get("share"));
        assertEquals("chatgpt", setup.defaults.get("launch"));
        assertEquals(new HashSet<>(Arrays.asList("claude-1")), setup.desktop);
        assertEquals("lumo", setup.providerOrder.get(0));
        assertEquals(9, setup.providerOrder.size()); // the saved order + the providers it didn't name
        assertEquals("oled", setup.settings.get("theme_mode"));
        assertEquals("green", setup.settings.get("theme_palette"));
        assertEquals(130, setup.settings.get("text_zoom"));
        assertEquals(false, setup.settings.get("block_trackers"));
        assertEquals("Explain like I'm 5", setup.settings.get("ask_duck_suffix"));
        assertEquals("s1", setup.userScripts.getJSONObject(0).getString("id"));
        assertEquals(0, setup.skipped);
    }

    @Test
    public void exportWritesTheDefaultForAStoredValueTheAppWouldIgnore() throws Exception {
        Map<String, Object> prefs = new HashMap<>();
        prefs.put("theme_mode", "neon");
        prefs.put("max_live_tabs", 99);
        JSONObject settings = new JSONObject(SetupFile.export(prefs, "1.0.0", "t")).getJSONObject("settings");
        assertEquals("system", settings.getString("theme_mode"));
        assertEquals(3, settings.getInt("max_live_tabs"));
    }

    @Test
    public void refusesFilesThatAreNotOursOrTooNew() {
        String[] bad = {
                "not json",
                "{\"format\":\"something-else\",\"version\":1,\"accounts\":[]}",
                "{\"format\":\"llmcentral-setup\",\"accounts\":[]}",            // no version
                "{\"format\":\"llmcentral-setup\",\"version\":2,\"accounts\":[]}", // newer format
                "{\"format\":\"llmcentral-setup\",\"version\":1}",              // no accounts
        };
        for (String text : bad) {
            try {
                SetupFile.parse(text, PALETTES);
                fail("accepted: " + text);
            } catch (SetupFile.BadFile expected) {
                assertFalse(expected.getMessage().isEmpty());
            }
        }
        StringBuilder huge = new StringBuilder();
        while (huge.length() <= SetupFile.MAX_BYTES) {
            huge.append("          ");
        }
        try {
            SetupFile.parse(huge.toString(), PALETTES);
            fail("accepted a file over the size limit");
        } catch (SetupFile.BadFile expected) {
            assertTrue(expected.getMessage().contains("too large"));
        }
    }

    @Test
    public void valuesThatDontFitAreSkippedAndCounted() throws Exception {
        String settings = "{\"theme_mode\":\"neon\",\"text_zoom\":999,\"max_live_tabs\":\"3\","
                + "\"theme_palette\":\"no-such\",\"block_trackers\":\"yes\",\"reduce_motion\":false,"
                + "\"unknown_future_key\":1}";
        String accounts = "[{\"id\":\"x-1\",\"provider\":\"future-ai\",\"name\":\"A\"},"
                + "{\"id\":\"bad id!\",\"provider\":\"claude\",\"name\":\"  Two\\nlines  \"},"
                + "{\"provider\":\"chatgpt\",\"name\":\"\"}, 5]";
        SetupFile.Setup setup = SetupFile.parse(file(settings, accounts), PALETTES);
        // 5 wrong settings + 2 unusable accounts (unknown provider, not an object); unknown keys are simply ignored.
        assertEquals(7, setup.skipped);
        assertEquals(1, setup.settings.size());
        assertEquals(false, setup.settings.get("reduce_motion"));
        assertEquals(2, setup.accounts.size());
        assertEquals("", setup.accounts.get(0).id);         // unusable id → the merge makes a new one
        assertEquals("Two lines", setup.accounts.get(0).name); // cleaned like a typed name
        assertEquals("ChatGPT", setup.accounts.get(1).name);   // empty name → the provider's name
        assertTrue(setup.accounts.get(1).visible);              // missing → shown
        assertNull(setup.providerOrder);
        assertNull(setup.userScripts);
    }

    @Test
    public void aFileWithTooManyAccountsKeepsOnlyTheFirstOnes() throws Exception {
        StringBuilder list = new StringBuilder("[");
        for (int i = 0; i < SetupFile.MAX_ACCOUNTS + 5; i++) {
            list.append(i == 0 ? "" : ",").append("{\"id\":\"c").append(i).append("\",\"provider\":\"claude\"}");
        }
        SetupFile.Setup setup = SetupFile.parse(file("{}", list.append("]").toString()), PALETTES);
        assertEquals(SetupFile.MAX_ACCOUNTS, setup.accounts.size());
        assertEquals("c0", setup.accounts.get(0).id);
        assertEquals(5, setup.skipped);
    }

    @Test
    public void scriptsWithoutCodeAreDropped() throws Exception {
        String text = "{\"format\":\"llmcentral-setup\",\"version\":1,\"accounts\":[],"
                + "\"user_scripts\":[{\"id\":\"a\",\"code\":\"x\"},{\"id\":\"b\"},\"text\"]}";
        SetupFile.Setup setup = SetupFile.parse(text, PALETTES);
        JSONArray scripts = setup.userScripts;
        assertEquals(1, scripts.length());
        assertEquals(2, setup.skipped);
    }
}
