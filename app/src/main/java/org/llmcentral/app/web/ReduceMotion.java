package org.llmcentral.app.web;

import android.content.Context;
import android.content.SharedPreferences;
import android.webkit.WebView;

import androidx.webkit.ScriptHandler;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.llmcentral.app.R;
import org.llmcentral.app.provider.ProviderSpec;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Setting "Reduce animations" (Settings → Appearance, owner 2026-11-06, <b>on by default</b>): every account's chat
 * pages are told that the user prefers less motion, so sites can switch off decorative animation.
 *
 * <p><b>Why it saves battery:</b> some sites animate all the time while you read. Lumo draws a full-screen animated
 * background every frame (measured in Chromium: about 1 s of work per second while idle, 30 ms with this setting);
 * ChatGPT's idle work drops too (7 → 2 ms per second). Sites that don't react to the wish (Gemini, Z.ai) are
 * unchanged. A hidden tab never animates anyway (TabManager pauses it).</p>
 *
 * <p><b>How:</b> the wish is the web's "prefers-reduced-motion" media feature. WebView only takes it from the phone's
 * own animation setting (Settings → Accessibility → Remove animations; Chromium reads Android's animator duration
 * scale) and has no per-app switch (none in androidx.webkit 1.17.1 or 1.18.0). So {@code assets/js/reduce_motion.js}
 * answers the question at <b>document start</b>, before the site's code asks it, through {@code matchMedia}. Like
 * {@link PageZoom}, the script is added to each tab before its first page, only for the provider's own https hosts (not
 * the shared Apple/Google sign-in pages or captcha frames), and a tab whose setting changes is reloaded once
 * ({@link #sync}). Without document-start scripts (very old WebView) nothing happens: a later script would be too
 * late, the sites have already asked.</p>
 *
 * <p>Docs: https://developer.android.com/reference/androidx/webkit/WebViewCompat#addDocumentStartJavaScript(android.webkit.WebView,java.lang.String,java.util.Set%3Cjava.lang.String%3E)</p>
 */
public final class ReduceMotion {

    /** Preference: true (or missing) = ask sites for less motion. */
    public static final String PREF = "reduce_motion";

    /** What a tab currently uses, kept on the tab's WebView itself (freed together with the tab). */
    private static final class State {
        boolean on;
        ScriptHandler script; // to remove the script when switched off
    }

    private ReduceMotion() {
        // Only static methods.
    }

    /** @return the saved setting; missing = on (owner's default). */
    public static boolean isOn(SharedPreferences prefs) {
        return prefs.getBoolean(PREF, true);
    }

    /** Saves the setting (call {@link #sync} for the open tabs afterwards). */
    public static void setOn(SharedPreferences prefs, boolean on) {
        prefs.edit().putBoolean(PREF, on).apply();
    }

    private static boolean isActive(WebView webView) {
        Object tag = webView.getTag(R.id.tag_reduce_motion);
        return tag instanceof State && ((State) tag).on;
    }

    /** Sets a tab up. Call while configuring a new tab (before it loads), or through {@link #sync} for an open one. */
    public static void apply(Context context, WebView webView, ProviderSpec provider, boolean on) {
        if (isActive(webView) == on) {
            return; // nothing changes (a new tab starts as "off": nothing to undo)
        }
        Object tag = webView.getTag(R.id.tag_reduce_motion);
        State state = tag instanceof State ? (State) tag : new State();
        webView.setTag(R.id.tag_reduce_motion, state);
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            if (on) {
                Set<String> rules = new LinkedHashSet<>();
                for (String domain : provider.inAppDomains()) {
                    rules.add("https://" + domain);
                    rules.add("https://*." + domain);
                }
                state.script = WebViewCompat.addDocumentStartJavaScript(webView,
                        Scripts.get(context, Scripts.REDUCE_MOTION), rules);
            } else if (state.script != null) {
                state.script.remove();
                state.script = null;
            }
        }
        state.on = on;
    }

    /** Makes an open tab follow the setting; a tab that changes is reloaded once (the sites ask when a page starts). */
    public static void sync(Context context, WebView tab, ProviderSpec provider, boolean on) {
        if (tab != null && isActive(tab) != on) {
            apply(context, tab, provider, on);
            tab.reload();
        }
    }
}
