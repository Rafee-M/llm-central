package org.llmcentral.app.debug;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;

import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.llmcentral.app.BuildConfig;
import org.llmcentral.app.provider.ProviderSpec;
import org.llmcentral.app.provider.Providers;

/**
 * <b>Debug builds only:</b> the Android side of the request log ({@link RequestLog}). Every call to this class
 * sits behind {@code if (BuildConfig.DEBUG)}; in a release build that is {@code if (false)}, which the Java
 * compiler leaves out, so R8 removes this class and release builds never record anything.
 *
 * <p>Three places see a site's requests (plan {@code 2026-10-16-tracker-blocking.md} §4, L-4; since 2026-11-08 each
 * of them also blocks trackers, and the log gets the real "blocked" answer):</p>
 * <ul>
 *   <li>a tab's {@code WebViewClient.shouldInterceptRequest} (MainActivity's logging client calls
 *       {@link #recordPage});</li>
 *   <li>a sign-in pop-up's own WebViewClient (web/PopupWindows calls {@link #recordPopup});</li>
 *   <li>each container's service worker client (web/WorkerBlocking calls {@link #recordWorker}): a worker is a
 *       site's background script, and its requests don't pass through the tab's WebViewClient
 *       (https://developer.android.com/reference/android/webkit/ServiceWorkerController).</li>
 * </ul>
 * All run on WebView's background threads, so only thread-safe code ({@link RequestLog}) is called from them.
 */
public final class RequestLogHooks {

    private RequestLogHooks() {
    }

    /**
     * Which account a tab's WebView belongs to: its container (profile) is named {@code acct_<account id>}
     * (web/Profiles); duck.ai uses the default container. Main thread (WebView methods), when the tab is set up.
     */
    public static String accountOf(WebView webView, ProviderSpec provider) {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            try {
                String name = WebViewCompat.getProfile(webView).getName();
                if (name.startsWith("acct_")) {
                    return name.substring("acct_".length());
                }
            } catch (RuntimeException e) {
                countFailure(e); // as web/Profiles.cookieManager: never let the log break setting up a tab
            }
        }
        // Default container: duck.ai, or (WebView without profiles) the provider's only account, whose id is the
        // provider id (account/AccountStore).
        return provider.isDuck() ? Providers.DUCK_ID : provider.id;
    }

    /** A tab's request (any thread). {@code blocked} = the app answered it instead of the network. */
    public static void recordPage(String accountId, ProviderSpec provider, WebResourceRequest request,
                                  String pageHost, boolean blocked) {
        try {
            RequestLog.get().record(accountId, provider.id, RequestLog.PAGE, String.valueOf(request.getUrl()),
                    request.getMethod(), request.isForMainFrame(), pageHost, blocked, System.currentTimeMillis());
        } catch (RuntimeException e) {
            countFailure(e);
        }
    }

    /**
     * A worker's request (any thread): web/WorkerBlocking's client, which answers it first. {@code blocked} = the
     * app answered it instead of the network.
     */
    public static void recordWorker(String accountId, String providerId, WebResourceRequest request,
                                    boolean blocked) {
        try {
            RequestLog.get().record(accountId, providerId, RequestLog.WORKER, String.valueOf(request.getUrl()),
                    request.getMethod(), false, null, blocked, System.currentTimeMillis());
        } catch (RuntimeException e) {
            countFailure(e);
        }
    }

    /** A sign-in pop-up's request (any thread; web/PopupWindows). {@code pageHost} = the pop-up's page. */
    public static void recordPopup(String accountId, String providerId, WebResourceRequest request, String pageHost,
                                   boolean blocked) {
        try {
            RequestLog.get().record(accountId, providerId, RequestLog.POPUP, String.valueOf(request.getUrl()),
                    request.getMethod(), request.isForMainFrame(), pageHost, blocked, System.currentTimeMillis());
        } catch (RuntimeException e) {
            countFailure(e);
        }
    }

    /**
     * A bug in the log must never change how the app behaves: an exception on WebView's background thread would
     * switch the whole app to "safe mode" (MainActivity's uncaught-error handler, VERIFICATION.md O-M1), which
     * is exactly what the measurement must not cause. So it is only written to Logcat.
     */
    private static void countFailure(RuntimeException e) {
        android.util.Log.w("RequestLog", "Couldn't record a request", e);
    }

    /** First "#" line of the export: which app, Android and WebView versions were measured. */
    public static String about(Context context) {
        PackageInfo webView = WebViewCompat.getCurrentWebViewPackage(context);
        return "app " + BuildConfig.VERSION_NAME + " · Android " + Build.VERSION.RELEASE + " (API "
                + Build.VERSION.SDK_INT + ") · WebView " + (webView != null ? webView.versionName : "unknown")
                + " · multi-profile " + WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE);
    }
}
