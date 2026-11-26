package org.llmcentral.app.backup;

import org.llmcentral.app.provider.ProviderSpec;
import org.llmcentral.app.provider.SignInHosts;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The rules for moving login cookies in and out of a file (plan {@code 2026-11-08-setup-export.md} §7). The WebView
 * calls themselves are in {@link LoginJar}; this class is plain Java so LoginCookiesTest checks it on the computer.
 *
 * <p><b>Out:</b> WebView can't list "all cookies"; it only answers "which cookies would be sent to this address?".
 * So for each account we ask for every address of its provider ({@link #urls}). The answer
 * ({@code CookieManagerCompat.getCookieInfo}) is one line per cookie, written by Chromium as
 * {@code name=value; domain=.chatgpt.com; path=/; expires=…; secure; httponly; samesite=lax}.</p>
 *
 * <p><b>In:</b> such a line is almost what {@code CookieManager.setCookie(url, line)} wants. One detail matters
 * ({@link #forImport}): Chromium writes {@code domain=} for every cookie, with a leading dot when the cookie is
 * shared with sub-domains and <b>without</b> one when it belongs to exactly one host. Setting a cookie <i>with</i> a
 * {@code domain=} always makes it a shared one (and a {@code __Host-} cookie is refused), so for a one-host cookie
 * the {@code domain=} part is taken out and the cookie is set for {@code https://<that host>/}.</p>
 */
public final class LoginCookies {

    /** A longer line is no real cookie (Chromium's own limit for name + value is 4,096 bytes). */
    static final int MAX_LINE = 8192;

    private LoginCookies() {
    }

    /**
     * @return the hosts whose cookies make up a login at this provider: its start page's host, its in-app domains
     *         and, for every provider but duck.ai, the shared Apple/Google sign-in pages
     */
    public static List<String> hosts(ProviderSpec provider) {
        Set<String> hosts = new LinkedHashSet<>();
        try {
            String home = URI.create(provider.homeUrl).getHost();
            if (home != null) {
                hosts.add(home.toLowerCase(Locale.ROOT));
            }
        } catch (IllegalArgumentException e) {
            // no start page host: the domains below still count
        }
        for (String domain : provider.inAppDomains()) {
            hosts.add(domain);
        }
        if (!provider.isDuck()) {
            for (String host : SignInHosts.HOSTS) {
                hosts.add(host);
            }
        }
        return new ArrayList<>(hosts);
    }

    /** @return the addresses to ask WebView's cookie jar about: one per host, then {@link #extraUrls} */
    public static List<String> urls(ProviderSpec provider) {
        List<String> urls = new ArrayList<>();
        for (String host : hosts(provider)) {
            urls.add("https://" + host + "/");
        }
        for (String url : extraUrls(provider.id)) {
            urls.add(url);
        }
        return urls;
    }

    /**
     * Addresses asked on top of the hosts' start pages. WebView only returns the cookies it would <i>send</i> to an
     * address, so a login cookie kept on another sub-domain, or for a deeper path only, is missed at {@code /}. A deep
     * address also returns the cookies of every path above it ({@code /api/auth/refresh} → {@code /api/}, {@code /}).
     * Every cookie found here still has to pass {@link #belongsTo} on import.
     */
    static String[] extraUrls(String providerId) {
        switch (providerId) {
            case "venice":
                // [measured 2026-11-26, curl to Clerk's API] "__client" (Clerk's long-lived session) is set with
                // Domain=clerk.venice.ai; venice.ai only gets "__client_uat" (measured) and the short "__session".
                return new String[]{"https://clerk.venice.ai/"};
            case "lumo":
                // [inference, not measured] Proton keeps its session cookies (AUTH-…, REFRESH-…) under /api/ paths.
                return new String[]{"https://lumo.proton.me/api/auth/refresh",
                        "https://account.proton.me/api/auth/refresh"};
            default:
                return new String[0];
        }
    }

    /**
     * Turns a line from a file into what {@code setCookie} needs.
     *
     * @return {url, cookie line}, or null if the line isn't a cookie of this provider (then it is skipped)
     */
    public static String[] forImport(String line, ProviderSpec provider) {
        if (line == null || line.isEmpty() || line.length() > MAX_LINE) {
            return null;
        }
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                return null; // a line break or control character never belongs in a cookie
            }
        }
        // Parts are separated by "; "; the first is name=value (a cookie value can't contain a semicolon).
        String[] parts = line.split("; ");
        String domain = null;
        StringBuilder withoutDomain = new StringBuilder(parts[0]);
        for (int i = 1; i < parts.length; i++) {
            if (domain == null && parts[i].startsWith("domain=")) {
                domain = parts[i].substring("domain=".length());
            } else {
                withoutDomain.append("; ").append(parts[i]);
            }
        }
        if (domain == null) {
            return null; // without it we can't know which site the cookie is for
        }
        boolean oneHostOnly = !domain.startsWith(".");
        String host = oneHostOnly ? domain : domain.substring(1);
        if (!host.matches("[a-z0-9-]+(\\.[a-z0-9-]+)+") || !belongsTo(provider, host)) {
            return null;
        }
        return new String[]{"https://" + host + "/", oneHostOnly ? withoutDomain.toString() : line};
    }

    /**
     * A file must not plant cookies for sites that aren't the account's: the cookie's host has to be one of the
     * provider's hosts, a sub-domain of one, or a parent of one (".google.com" for gemini.google.com).
     */
    static boolean belongsTo(ProviderSpec provider, String host) {
        for (String own : hosts(provider)) {
            if (host.equals(own) || host.endsWith("." + own) || own.endsWith("." + host)) {
                return true;
            }
        }
        return false;
    }
}
