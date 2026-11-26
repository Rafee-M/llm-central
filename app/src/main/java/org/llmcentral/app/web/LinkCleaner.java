package org.llmcentral.app.web;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import org.llmcentral.app.provider.ProviderSpec;

/**
 * The long-press link menu's rules (roadmap card E, competitor.md I-2): which links get the menu ({@link #offersMenu})
 * and how a link loses its tracking parameters before the menu ({@code ui/LinkMenu}) shows, opens, copies or shares it. Example: ChatGPT adds {@code ?utm_source=chatgpt.com} to every source it
 * cites; the site you open then learns where you came from.
 *
 * <p><b>What is removed:</b> only query parameters whose <i>name</i> is a known tracker: every {@code utm_…} and the
 * exact names in {@link #NAMES} (click ids of ad and social networks, mailing-list ids; the common entries of the
 * ClearURLs and uBlock Origin "removeparam" lists). The path, the fragment ({@code #…}) and all other parameters
 * stay exactly as they were, so a link never breaks; an address without trackers comes back as the same string.</p>
 *
 * <p>Plain Java (no {@code android.net.Uri}), so LinkCleanerTest checks it on the computer. To add a parameter:
 * one entry in {@link #NAMES} (lower case) and a line in the test.</p>
 */
public final class LinkCleaner {

    /** Parameter names (compared in lower case) that only track: never needed to show the page. */
    static final Set<String> NAMES = new HashSet<>(Arrays.asList(
            "fbclid", "gclid", "gclsrc", "dclid", "gbraid", "wbraid", "msclkid", "twclid", "ttclid", "li_fat_id",
            "igshid", "igsh", "yclid", "ysclid", "mc_cid", "mc_eid", "mkt_tok", "_hsenc", "_hsmi", "__hstc", "__hssc",
            "__hsfp", "hsctatracking", "_openstat", "oly_anon_id", "oly_enc_id", "vero_conv", "vero_id", "wickedid",
            "rb_clickid", "s_cid", "ref_src"));

    private LinkCleaner() {
    }

    /** @return true for http(s) links with a host: the only ones the long-press menu is offered for */
    public static boolean isMenuLink(String url) {
        if (url == null) {
            return false;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        int start = lower.startsWith("https://") ? 8 : lower.startsWith("http://") ? 7 : -1;
        return start > 0 && url.length() > start;
    }

    /**
     * Whether a long-press on this link opens the app's menu (MainActivity.onTabLongPress): only web links that
     * <b>leave</b> the site, i.e. the ones a tap sends to the browser ({@link ProviderSpec#loadsInApp} is false; the
     * same rule as the tab's {@code shouldOverrideUrlLoading}). The site's own links keep their long-press, because a
     * chat site may use it for its own menu (e.g. on its chat list).
     *
     * @param host the link's host ({@code Uri.getHost()}), or null if it has none
     */
    public static boolean offersMenu(String url, String host, ProviderSpec provider) {
        return isMenuLink(url) && host != null && !host.isEmpty() && !provider.loadsInApp(host);
    }

    /** @return the link without tracking parameters; the same string if it has none (null stays null) */
    public static String clean(String url) {
        if (url == null) {
            return null;
        }
        int hash = url.indexOf('#');
        String beforeFragment = hash >= 0 ? url.substring(0, hash) : url;
        int question = beforeFragment.indexOf('?');
        if (question < 0) {
            return url;
        }
        StringBuilder kept = new StringBuilder();
        boolean removed = false;
        for (String part : beforeFragment.substring(question + 1).split("&", -1)) {
            int equals = part.indexOf('=');
            String name = (equals >= 0 ? part.substring(0, equals) : part).toLowerCase(Locale.ROOT);
            if (name.startsWith("utm_") || NAMES.contains(name)) {
                removed = true;
                continue;
            }
            if (kept.length() > 0) {
                kept.append('&');
            }
            kept.append(part);
        }
        if (!removed) {
            return url;
        }
        return beforeFragment.substring(0, question) + (kept.length() > 0 ? "?" + kept : "")
                + (hash >= 0 ? url.substring(hash) : "");
    }
}
