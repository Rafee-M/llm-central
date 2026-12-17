package org.llmcentral.app.storage;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.webkit.Profile;
import androidx.webkit.ProfileStore;
import androidx.webkit.WebViewFeature;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.llmcentral.app.account.Account;
import org.llmcentral.app.backup.LoginJar;
import org.llmcentral.app.web.Profiles;

/**
 * Settings → Data &amp; tools → "Delete site data, keep logins" (owner, 2026-12-02; plan
 * {@code docs/superpowers/plans/2026-12-02-storage-report-and-site-data.md}).
 *
 * <p><b>The problem:</b> every account container keeps, next to its login cookies, whatever the website stored for
 * itself: localStorage, IndexedDB, service workers and their Cache Storage. That is <i>site data</i>, not cache, so
 * neither our "Clear cache" nor Android's touches it (Chromium {@code aw_browser_context.cc}: it lives in
 * {@code app_webview/}, the cache in the cache folder). WebView has no call that deletes "everything except cookies":
 * {@code WebStorageCompat.deleteBrowsingData} deletes everything including cookies, the classic
 * {@code WebStorage.deleteAllData} keeps cookies but also service workers (Chromium {@code aw_quota_manager_bridge.cc}).</p>
 *
 * <p><b>How it works,</b> per account with its own container (never duck.ai: its chats live in its site data and it has
 * no login): copy the login cookies (backup/LoginJar.read: the provider's hosts and the shared sign-in hosts) → close
 * the account's tab (a container can only be emptied safely with no page in it) → empty the container
 * (web/Profiles.wipe, which waits until WebView has finished) → put the cookies back (LoginJar.putBack). This is the
 * same machinery as "Export setup and logins", so the same limit applies: a site that keeps its sign-in outside
 * cookies, or chats only on the phone (e.g. Venice), loses them. The Settings warning says so.</p>
 *
 * <p>{@link #targets} is plain Java (SiteDataCleanerTest); {@link #run} needs WebView and the main thread.</p>
 */
public final class SiteDataCleaner {

    private static final String TAG = "SiteDataCleaner";

    /** Longest wait for WebView to finish emptying the containers before the screen goes on anyway. */
    static final long TIME_LIMIT_MS = 10_000;

    /** What the cleaner needs from the screen (MainActivity). All calls on the main thread. */
    public interface Host {
        List<Account> accounts();

        /** Closes these accounts' tabs in this screen and marks them for the app's other screen (account/SignOuts). */
        void closeTabs(List<Account> accounts);

        /** Called once when all containers are done (or the time limit passed): reopen what was on screen. */
        void cleaned(int accounts);
    }

    private SiteDataCleaner() {
    }

    /**
     * @return true if this phone's WebView can do it: separate containers (else every account shares duck.ai's) and
     *         cookie details (else the cookies couldn't be put back as they were)
     */
    public static boolean isSupported() {
        return WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)
                && WebViewFeature.isFeatureSupported(WebViewFeature.GET_COOKIE_INFO);
    }

    /**
     * @param existingProfiles names of the containers that exist (ProfileStore.getAllProfileNames)
     * @return the accounts to clean, in list order: every account but duck.ai whose own container exists (accounts never
     *         opened have none, so there is nothing to delete)
     */
    static List<Account> targets(List<Account> accounts, Collection<String> existingProfiles) {
        Set<String> existing = new HashSet<>(existingProfiles);
        List<Account> out = new ArrayList<>();
        for (Account a : accounts) {
            String profile = a.profileName();
            if (!a.isDuck() && profile != null && existing.contains(profile)) {
                out.add(a);
            }
        }
        return out;
    }

    /** Runs the clean-up (main thread). {@link Host#cleaned} is called exactly once, also when there is nothing to do. */
    public static void run(Context context, Host host) {
        if (isSupported()) {
            clean(context, host);
        } else {
            host.cleaned(0);
        }
    }

    private static void clean(Context context, Host host) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            return; // run() checked it; written here too because lint only sees a check in the same method
        }
        ProfileStore store = ProfileStore.getInstance();
        List<Account> targets = targets(host.accounts(), store.getAllProfileNames());
        if (targets.isEmpty()) {
            host.cleaned(0);
            return;
        }
        // 1. Copy the logins first, while the containers still hold them.
        Map<String, List<String>> logins = LoginJar.read(targets);
        // 2. No page may keep using a container while it is emptied (it could write its storage straight back).
        host.closeTabs(targets);

        Handler main = new Handler(Looper.getMainLooper());
        boolean[] finished = {false};
        int[] left = {targets.size()};
        Runnable finish = () -> {
            if (finished[0]) {
                return;
            }
            finished[0] = true;
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
                // Older WebView: Profiles.wipe fell back to WebStorage.deleteAllData, which leaves the cache. Their tabs
                // are closed, so every account container's cache can be emptied the usual way now.
                Profiles.clearClosedProfileCaches(context, Collections.emptySet());
            }
            host.cleaned(targets.size());
        };
        Runnable one = () -> {
            if (--left[0] == 0) {
                finish.run();
            }
        };
        main.postDelayed(finish, TIME_LIMIT_MS); // WebView normally answers in well under a second
        // 3. Empty each container (cookies too: no API spares them), 4. then put its login cookies back. Always in
        // this order and always both, so an account is emptied even if none of its cookies can be put back.
        for (Account account : targets) {
            try {
                Profile profile = store.getProfile(account.profileName());
                if (profile == null) {
                    one.run();
                    continue;
                }
                List<String> lines = logins.get(account.id);
                Profiles.wipe(profile, () -> {
                    if (lines != null) {
                        LoginJar.putBack(account, lines);
                    }
                    one.run();
                });
            } catch (RuntimeException e) {
                Log.w(TAG, "Couldn't clean one account's site data", e);
                one.run();
            }
        }
    }
}
