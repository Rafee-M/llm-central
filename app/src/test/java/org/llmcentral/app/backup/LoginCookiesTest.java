package org.llmcentral.app.backup;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.llmcentral.app.provider.Providers;

import java.util.List;

/** Which addresses are asked for cookies, and how a cookie line from a file is set again. */
public class LoginCookiesTest {

    @Test
    public void asksEveryHostOfTheProviderOnce() {
        List<String> gemini = LoginCookies.urls(Providers.GEMINI);
        assertEquals("[https://gemini.google.com/, https://appleid.apple.com/, https://idmsa.apple.com/, "
                + "https://accounts.google.com/]", gemini.toString());
        // The start page's host comes first even when only its parent domain is listed (chat.z.ai / z.ai).
        assertEquals("https://chat.z.ai/", LoginCookies.urls(Providers.ZAI).get(0));
        assertTrue(LoginCookies.urls(Providers.ZAI).contains("https://z.ai/"));
        // duck.ai has no sign-in: never the shared sign-in pages.
        assertEquals("[https://duck.ai/, https://duckduckgo.com/]", LoginCookies.urls(Providers.DUCK).toString());
    }

    @Test
    public void asksWhereLoginsLiveOutsideTheStartPages() {
        // Venice: Clerk keeps its long-lived session cookie on clerk.venice.ai, never sent to https://venice.ai/.
        assertTrue(LoginCookies.urls(Providers.VENICE).contains("https://clerk.venice.ai/"));
        // Lumo: Proton's session cookies sit under /api/…; a deep address also returns every cookie of the paths above.
        List<String> lumo = LoginCookies.urls(Providers.LUMO);
        assertTrue(lumo.contains("https://lumo.proton.me/api/auth/refresh"));
        assertTrue(lumo.contains("https://account.proton.me/api/auth/refresh"));
        // The extra addresses' cookies can be imported again (they belong to the provider).
        assertArrayEquals(new String[]{"https://clerk.venice.ai/", "__client=x; domain=.clerk.venice.ai; path=/"},
                LoginCookies.forImport("__client=x; domain=.clerk.venice.ai; path=/", Providers.VENICE));
    }

    @Test
    public void sharedCookieKeepsItsDomain() {
        String line = "__Secure-session=abc.def; domain=.chatgpt.com; path=/; expires=Sat, 14 Nov 2027 10:00:00 GMT; "
                + "secure; httponly; samesite=lax";
        assertArrayEquals(new String[]{"https://chatgpt.com/", line}, LoginCookies.forImport(line, Providers.CHATGPT));
    }

    @Test
    public void oneHostCookieLosesItsDomain() {
        // No leading dot = the cookie belongs to this host only. With "domain=" a __Host- cookie would be refused.
        String[] c = LoginCookies.forImport("__Host-csrf=x%7Cy; domain=chatgpt.com; path=/; secure; samesite=lax",
                Providers.CHATGPT);
        assertArrayEquals(new String[]{"https://chatgpt.com/", "__Host-csrf=x%7Cy; path=/; secure; samesite=lax"}, c);
        // A sub-domain of the provider, and a value that itself contains "domain=".
        c = LoginCookies.forImport("a=domain=x; domain=auth.openai.com; path=/", Providers.CHATGPT);
        assertArrayEquals(new String[]{"https://auth.openai.com/", "a=domain=x; path=/"}, c);
    }

    @Test
    public void onlyTheProvidersOwnSitesAreAccepted() {
        assertNull(LoginCookies.forImport("sid=1; domain=.bank.example; path=/", Providers.CHATGPT));
        assertNull(LoginCookies.forImport("sid=1; domain=.claude.ai; path=/", Providers.CHATGPT));
        assertNull(LoginCookies.forImport("sid=1; domain=.com; path=/", Providers.CHATGPT));        // no site at all
        assertNull(LoginCookies.forImport("sid=1; domain=notchatgpt.com; path=/", Providers.CHATGPT));
        // The parent of an own host (Google's cookies live on .google.com) and the shared sign-in page count.
        assertTrue(LoginCookies.forImport("SID=1; domain=.google.com; path=/", Providers.GEMINI) != null);
        assertTrue(LoginCookies.forImport("LSID=1; domain=accounts.google.com; path=/", Providers.CHATGPT) != null);
        assertNull(LoginCookies.forImport("LSID=1; domain=accounts.google.com; path=/", Providers.DUCK));
        assertFalse(LoginCookies.belongsTo(Providers.CLAUDE, "aude.ai"));
    }

    @Test
    public void brokenLinesAreSkipped() {
        assertNull(LoginCookies.forImport(null, Providers.CLAUDE));
        assertNull(LoginCookies.forImport("", Providers.CLAUDE));
        assertNull(LoginCookies.forImport("a=1; path=/", Providers.CLAUDE));                          // no domain
        assertNull(LoginCookies.forImport("a=1; domain=.claude.ai\r\nSet-Cookie: b=2", Providers.CLAUDE));
        assertNull(LoginCookies.forImport("a=1; domain=.CLAUDE.ai/x; path=/", Providers.CLAUDE));
        StringBuilder huge = new StringBuilder("a=");
        for (int i = 0; i < LoginCookies.MAX_LINE; i++) {
            huge.append('x');
        }
        assertNull(LoginCookies.forImport(huge + "; domain=.claude.ai; path=/", Providers.CLAUDE));
    }
}
