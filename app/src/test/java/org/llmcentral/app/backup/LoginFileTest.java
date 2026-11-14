package org.llmcentral.app.backup;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The logins file: key shape, lock → open, and every way opening must fail. */
public class LoginFileTest {

    private final SecureRandom random = new SecureRandom();

    @Test
    public void keyHas64SymbolsWithoutLookAlikes() {
        String key = LoginFile.newKey(random);
        assertEquals(64, key.length());
        assertTrue(key.matches("[A-HJ-KM-NP-Z1-9#=]{64}")); // no I, L, O, 0
        assertNotEquals(key, LoginFile.newKey(random));
        String shown = LoginFile.grouped(key);
        assertEquals(16, shown.split(" ").length);
        assertEquals(64 + 15, shown.length());
    }

    @Test
    public void typedKeyIsCleaned() {
        String key = LoginFile.newKey(random);
        String typed = "  " + LoginFile.grouped(key).toLowerCase().replace(" ", "  \n") + "-";
        assertEquals(key, LoginFile.cleanKey(typed));
        assertNull(LoginFile.cleanKey(key.substring(1)));          // too short
        assertNull(LoginFile.cleanKey(key.substring(1) + "0"));    // a symbol keys never have
        assertNull(LoginFile.cleanKey(null));
    }

    @Test
    public void lockedFileOpensWithItsKeyOnly() throws Exception {
        String key = LoginFile.newKey(random);
        byte[] plain = "{\"setup\":{},\"logins\":{}} äöü".getBytes(StandardCharsets.UTF_8);
        byte[] file = LoginFile.seal(key, plain, random);
        assertTrue(LoginFile.isSealed(file));
        assertFalse(LoginFile.isSealed("{\"format\":\"llmcentral-setup\"}".getBytes(StandardCharsets.UTF_8)));
        assertArrayEquals(plain, LoginFile.open(key, file));
        assertFalse("the text must not be readable in the file",
                new String(file, StandardCharsets.ISO_8859_1).contains("logins\":"));
        assertOpenFails(LoginFile.newKey(random), file, "key");
        // The same text locked twice gives different files (fresh salt and nonce each time).
        assertFalse(Arrays.equals(file, LoginFile.seal(key, plain, random)));
    }

    @Test
    public void changedOrCutFileIsRefused() throws Exception {
        String key = LoginFile.newKey(random);
        byte[] file = LoginFile.seal(key, "secret".getBytes(StandardCharsets.UTF_8), random);
        for (int at : new int[]{20, 30, 40, file.length - 1}) { // salt, salt, nonce, tag
            byte[] changed = file.clone();
            changed[at] ^= 1;
            assertOpenFails(key, changed, "key");
        }
        assertOpenFails(key, Arrays.copyOf(file, file.length - 3), "key");
        assertOpenFails(key, Arrays.copyOf(file, 30), "isn’t");
        byte[] newer = file.clone();
        newer[18] = 2; // the version byte
        assertOpenFails(key, newer, "newer version");
    }

    @Test
    public void contentsRoundTrip() throws Exception {
        Map<String, List<String>> logins = new LinkedHashMap<>();
        logins.put("chatgpt", Arrays.asList("a=1; domain=.chatgpt.com; path=/", "b=\"x\"; domain=chatgpt.com; path=/"));
        logins.put("claude", Collections.singletonList("s=k; domain=.claude.ai; path=/; secure"));
        String text = LoginFile.pack("{\"format\":\"llmcentral-setup\",\"version\":1}", logins);
        LoginFile.Contents c = LoginFile.unpack(text);
        assertEquals(logins, c.logins);
        assertTrue(c.setupJson.contains("llmcentral-setup"));
        // Anything that isn't a text line is dropped; a file without a setup part is refused.
        c = LoginFile.unpack("{\"setup\":{},\"logins\":{\"a\":[1,null,\"x=1\"],\"b\":\"no list\",\"c\":[]}}");
        assertEquals(Collections.singletonMap("a", Collections.singletonList("x=1")), c.logins);
        try {
            LoginFile.unpack("{\"logins\":{}}");
            fail("no setup part");
        } catch (LoginFile.BadFile expected) {
            // refused
        }
    }

    @Test
    public void exportedSetupSurvivesTheWholeTrip() throws Exception {
        // What the app does: setup text → pack with logins → lock → (file) → open → unpack → the normal setup check.
        Map<String, Object> prefs = new java.util.HashMap<>();
        prefs.put("accounts", "{\"v\":1,\"accounts\":[{\"id\":\"duck\",\"provider\":\"duck\",\"name\":\"duck.ai\",\"visible\":true},"
                + "{\"id\":\"claude\",\"provider\":\"claude\",\"name\":\"Work\",\"visible\":true}]}");
        prefs.put("max_live_tabs", 5);
        String setupText = SetupFile.export(prefs, "2.0.0", "2026-11-14T12:00:00Z");
        Map<String, List<String>> logins =
                Collections.singletonMap("claude", Collections.singletonList("sessionKey=sk; domain=.claude.ai; path=/; secure"));
        String key = LoginFile.newKey(random);
        byte[] file = LoginFile.seal(key, LoginFile.pack(setupText, logins).getBytes(StandardCharsets.UTF_8), random);

        String typed = LoginFile.cleanKey(LoginFile.grouped(key).toLowerCase());
        LoginFile.Contents c = LoginFile.unpack(new String(LoginFile.open(typed, file), StandardCharsets.UTF_8));
        SetupFile.Setup setup = SetupFile.parse(c.setupJson, Collections.singleton("duck"));
        assertEquals(2, setup.accounts.size());
        assertEquals(5, setup.settings.get("max_live_tabs"));
        assertEquals(logins, c.logins);
        // A plain setup file is not mistaken for a locked one.
        assertFalse(LoginFile.isSealed(setupText.getBytes(StandardCharsets.UTF_8)));
    }

    private static void assertOpenFails(String key, byte[] file, String messagePart) {
        try {
            LoginFile.open(key, file);
            fail("opened");
        } catch (LoginFile.BadFile e) {
            assertTrue(e.getMessage(), e.getMessage().contains(messagePart));
        }
    }
}
