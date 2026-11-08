package org.llmcentral.app.web;

import android.content.Context;
import android.webkit.ServiceWorkerClient;
import android.webkit.ServiceWorkerController;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;

import androidx.webkit.Profile;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.llmcentral.app.BuildConfig;
import org.llmcentral.app.account.Account;
import org.llmcentral.app.debug.RequestLogHooks;
import org.llmcentral.app.provider.Providers;

import java.util.HashSet;
import java.util.Set;

/**
 * "Block trackers" for a site's <b>workers</b> (2026-11-08; plan
 * {@code docs/superpowers/plans/2026-11-08-tracker-blocking-recheck.md} E5).
 *
 * <p>A worker is a script a page starts in the background: a <i>service worker</i> (it keeps running between
 * visits, e.g. for offline use or notifications) or a <i>shared worker</i>. WebView does <b>not</b> ask the tab's
 * {@code WebViewClient.shouldInterceptRequest} about their requests: a request without a page frame goes to the
 * container's {@link ServiceWorkerClient} instead (Chromium {@code AwContentBrowserClient::WillCreateURLLoaderFactory}:
 * "A service worker and worker subresources set nullptr to |frame|"; {@code AwProxyingURLLoaderFactory} then asks
 * {@code GetServiceWorkerIoThreadClient}). Without a client here, those requests skipped the tracker list.
 * https://developer.android.com/reference/android/webkit/ServiceWorkerController</p>
 *
 * <p>Each container (androidx.webkit {@link Profile}: one per account, plus the default one) has <b>one</b> such
 * client, so it is set once per container per app process. It answers exactly like a tab ({@link TrackerBlocking}:
 * same list, same switch, page loads never blocked). Debug builds also count each request in the request log.</p>
 *
 * <p>Cost: one Java call per worker request (rare; none in either phone log) plus the list match (≈ 0.1 µs).</p>
 */
public final class WorkerBlocking {

    // Containers that already have the client (main thread only).
    private static final Set<String> covered = new HashSet<>();

    private WorkerBlocking() {
    }

    /**
     * The default container: duck.ai, and every provider's only account on a WebView without profiles. Called in
     * {@code MainActivity.onCreate} before any tab loads (main thread).
     */
    public static void coverDefault(Context context) {
        if (covered.add(Profile.DEFAULT_PROFILE_NAME)) {
            install(ServiceWorkerController.getInstance(), context.getApplicationContext(),
                    Providers.DUCK_ID, Providers.DUCK_ID);
        }
    }

    /** An account's own container, right after the WebView joined it ({@link Profiles#attach}; main thread). */
    public static void cover(WebView webView, Account account) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            Profile profile = WebViewCompat.getProfile(webView);
            if (covered.add(profile.getName())) {
                install(profile.getServiceWorkerController(), webView.getContext().getApplicationContext(),
                        account.id, account.providerId);
            }
        }
    }

    // The application context, never an activity's: the client lives as long as the app process.
    private static void install(ServiceWorkerController controller, Context app, String accountId,
                                String providerId) {
        controller.setServiceWorkerClient(new ServiceWorkerClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebResourceRequest request) {
                WebResourceResponse answer = TrackerBlocking.answer(app, request);
                if (BuildConfig.DEBUG) {
                    RequestLogHooks.recordWorker(accountId, providerId, request, answer != null);
                }
                return answer;
            }
        });
    }
}
