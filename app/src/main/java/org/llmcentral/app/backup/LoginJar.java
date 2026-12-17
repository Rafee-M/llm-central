package org.llmcentral.app.backup;

import android.webkit.CookieManager;

import androidx.webkit.CookieManagerCompat;
import androidx.webkit.Profile;
import androidx.webkit.ProfileStore;
import androidx.webkit.WebViewFeature;

import org.llmcentral.app.account.Account;
import org.llmcentral.app.provider.ProviderSpec;
import org.llmcentral.app.provider.Providers;
import org.llmcentral.app.web.Profiles;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads the login cookies out of each account's container and puts them back (the WebView side of the logins file;
 * the rules are in {@link LoginCookies}). All methods must run on the <b>main thread</b>: WebView's profile calls
 * require it.
 *
 * <p>Android concept: every account has its own WebView <i>profile</i> (web/Profiles) with its own cookie jar;
 * duck.ai, and every account on a phone whose WebView has no profiles, uses the app-wide jar
 * ({@code CookieManager.getInstance()}).</p>
 */
public final class LoginJar {

    private LoginJar() {
    }

    /**
     * @return true if this phone's WebView can tell us each cookie's details (domain, expiry, flags). Without them a
     *         cookie can't be re-created faithfully, so logins can't be exported (the setup file still can).
     */
    public static boolean canRead() {
        return WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO);
    }

    /** @return account id → its cookie lines; accounts without cookies (never opened, signed out) are left out */
    public static Map<String, List<String>> read(List<Account> accounts) {
        Map<String, List<String>> logins = new LinkedHashMap<>();
        if (WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO)) {
            for (Account account : accounts) {
                CookieManager jar = account.isDuck() ? null : jar(account);
                if (jar == null) {
                    continue; // duck.ai has no sign-in; or the container was never created: nothing to export
                }
                Set<String> lines = new LinkedHashSet<>(); // one cookie can match several of the addresses
                for (String url : LoginCookies.urls(Providers.find(account.providerId))) {
                    // Docs: https://developer.android.com/reference/androidx/webkit/CookieManagerCompat
                    lines.addAll(CookieManagerCompat.getCookieInfo(jar, url));
                }
                if (!lines.isEmpty()) {
                    logins.put(account.id, new ArrayList<>(lines));
                }
            }
        }
        return logins;
    }

    /**
     * Gives an account the logins from a file. An account with its own container is emptied first (cookies and site
     * data, as "Sign out" does), so the old session and the file's never mix; the shared jar is not emptied, the
     * cookies are only set. Its tab must be closed before. Lines that aren't cookies of the account's provider are
     * skipped.
     *
     * @param done runs on the main thread when the cookies are set (at once if there was nothing to set)
     */
    public static void restore(Account account, List<String> lines, Runnable done) {
        ProviderSpec provider = Providers.find(account.providerId);
        List<String[]> cookies = new ArrayList<>();
        for (String line : lines) {
            String[] cookie = LoginCookies.forImport(line, provider);
            if (cookie != null) {
                cookies.add(cookie);
            }
        }
        if (cookies.isEmpty()) {
            done.run();
            return;
        }
        String name = account.profileName();
        if (name != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            Profile profile = ProfileStore.getInstance().getOrCreateProfile(name);
            Profiles.wipe(profile, () -> {
                set(profile.getCookieManager(), cookies);
                done.run();
            });
        } else {
            set(CookieManager.getInstance(), cookies);
            done.run();
        }
    }

    /**
     * Puts login cookie lines into an account's container <b>without</b> emptying it first (storage/SiteDataCleaner
     * empties it itself, then calls this). Lines that aren't cookies of the account's provider are skipped, as in
     * {@link #restore}. Main thread.
     */
    public static void putBack(Account account, List<String> lines) {
        ProviderSpec provider = Providers.find(account.providerId);
        CookieManager jar = jar(account);
        if (provider == null || jar == null) {
            return;
        }
        List<String[]> cookies = new ArrayList<>();
        for (String line : lines) {
            String[] cookie = LoginCookies.forImport(line, provider);
            if (cookie != null) {
                cookies.add(cookie);
            }
        }
        if (!cookies.isEmpty()) {
            set(jar, cookies);
        }
    }

    private static void set(CookieManager jar, List<String[]> cookies) {
        for (String[] cookie : cookies) {
            jar.setCookie(cookie[0], cookie[1]);
        }
        jar.flush(); // to disk now: the app may be closed right after an import
    }

    /** The account's cookie jar; null if its container doesn't exist yet (the account was never opened). */
    private static CookieManager jar(Account account) {
        String name = account.profileName();
        if (name != null && WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            Profile profile = ProfileStore.getInstance().getProfile(name);
            return profile == null ? null : profile.getCookieManager();
        }
        return CookieManager.getInstance();
    }
}
