package org.llmcentral.app.ui;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.util.Log;
import android.view.KeyEvent;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;
import org.llmcentral.app.provider.ProviderSpec;
import org.llmcentral.app.theme.Scheme;
import org.llmcentral.app.theme.ThemeBridge;
import org.llmcentral.app.web.DialogWebViewClient;

import java.util.List;

/**
 * The first-start intro (owner, 2026-11-06; reworked 2026-12-11): page 1 welcomes the user, page 2 lets them choose
 * and order the providers (duck.ai too), page 3 asks for the main AI (assistant gesture + Share) and whether the app
 * opens where they left off. Shown once, on a new install only (account/FirstStart decides; MainActivity opens it).
 *
 * <p>Built like {@link AboutWindow}: a full-screen {@link Dialog} holding a {@link WebView} with a local page,
 * {@code assets/intro.html} (texts, layout and animation live there). The page shares the provider logos and the
 * drag-to-reorder code with Settings ({@code assets/lib/}). It only runs while it is open; its animations run once.</p>
 *
 * <p><b>Back:</b> on pages 2 and 3 it returns one page (the page's {@code handleBack()}); on page 1 it leaves the app
 * without finishing the intro, so it shows again next time ({@link Host#leave}).</p>
 */
public final class IntroWindow {

    private static final String TAG = "IntroWindow";

    /** What the intro tells the app (called on the main thread). */
    public interface Host {
        /** "Get started": {@code {"enabled":[ids],"order":[ids],"main":id,"startOnMain":bool}} (account/FirstStart). */
        void finished(String choiceJson);

        /** Back on the first page: leave the app; the intro shows again next time. */
        void leave();
    }

    private IntroWindow() {
    }

    /**
     * Opens the intro. Call on the main thread.
     *
     * <p>Lint warns about JavaScript in WebViews because a website could then use the bridge. Here it only ever shows
     * our own {@code intro.html} (links would go to the browser, file access is off), so the warning is switched off
     * for this method only, as in {@link AboutWindow#show}.</p>
     *
     * @param providers the providers in their current order (provider/ProviderOrder)
     */
    @SuppressLint("SetJavaScriptEnabled")
    public static Dialog show(Activity activity, List<ProviderSpec> providers, Host host) {
        Dialog dialog = new Dialog(activity);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        dialog.setCancelable(false); // only "Get started" or Back on the first page end it

        WebView webView = new WebView(activity);
        webView.setWebViewClient(new DialogWebViewClient(dialog::dismiss));
        webView.setWebChromeClient(new WebChromeClient());
        // The page scrolls only inside its own middle part (no scrollbar drawn there); the WebView itself never has to
        // scroll, so its own (native) scrollbars are switched off: the owner's phone showed one (2026-12-11).
        webView.setVerticalScrollBarEnabled(false);
        webView.setHorizontalScrollBarEnabled(false);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setAllowFileAccess(false);
        ws.setAllowContentAccess(false);

        final String info = infoJson(activity, providers);
        final boolean[] done = {false}; // one answer only, even if the page sent two
        webView.addJavascriptInterface(new Object() {
            @JavascriptInterface
            public String info() {
                return info;
            }

            @JavascriptInterface
            public void finish(String choiceJson) {
                activity.runOnUiThread(() -> {
                    if (done[0]) {
                        return;
                    }
                    done[0] = true;
                    host.finished(choiceJson);
                    dialog.dismiss();
                });
            }
        }, "AndroidIntro");
        webView.addJavascriptInterface(new ThemeBridge(activity), "AndroidTheme");
        webView.loadUrl("file:///android_asset/intro.html");

        dialog.setOnKeyListener((d, keyCode, event) -> {
            if (keyCode != KeyEvent.KEYCODE_BACK) {
                return false;
            }
            if (event.getAction() == KeyEvent.ACTION_UP) {
                webView.evaluateJavascript("window.handleBack ? handleBack() : false", handled -> {
                    if (!"true".equals(handled) && !done[0]) {
                        host.leave();
                    }
                });
            }
            return true;
        });
        dialog.setContentView(webView);
        // A WebView that isn't destroyed keeps its memory until Java's garbage collector finds it.
        dialog.setOnDismissListener(d -> webView.destroy());
        dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT);
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }
        return dialog;
    }

    /** {"name", "icon", "providers":[{"id","name","badge","color","single"}]} for the page. */
    private static String infoJson(Activity activity, List<ProviderSpec> providers) {
        JSONObject o = new JSONObject();
        try {
            o.put("name", String.valueOf(activity.getApplicationInfo().loadLabel(activity.getPackageManager())));
            o.put("icon", AboutWindow.iconDataUrl(activity));
            JSONArray list = new JSONArray();
            for (ProviderSpec p : providers) {
                list.put(new JSONObject().put("id", p.id).put("name", p.displayName).put("badge", p.badgeText)
                        .put("color", Scheme.hex(p.badgeColor)).put("single", !p.multiAccount));
            }
            o.put("providers", list);
        } catch (Exception e) {
            Log.w(TAG, "Intro info incomplete", e);
        }
        return o.toString();
    }
}
