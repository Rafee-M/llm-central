package org.llmcentral.app.storage;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Settings → Data &amp; tools → "Storage used": where the app's space on the phone goes (plan
 * {@code docs/superpowers/plans/2026-12-02-storage-report-and-site-data.md}).
 *
 * <p><b>Why this exists:</b> Android's App info shows one "User data" number, and its "Clear cache" button only empties
 * the cache folders. Most of what stays is WebView's <i>site data</i>: every account container keeps its logins
 * (cookies) <b>and</b> what the website itself stored (localStorage, IndexedDB, service workers and their Cache
 * Storage) in its own folder {@code app_webview/Default} or {@code app_webview/Profile <n>}, outside the cache folder
 * (verified in Chromium's {@code aw_browser_context.cc}: {@code BuildStoragePath} vs {@code BuildCachePath}).
 * This report splits the app's private folder into the same parts, so you can see which one is big.</p>
 *
 * <p><b>Groups</b> (every byte in exactly one):</p>
 * <ul>
 *   <li>{@link #cache}: the cache folders (websites' files, the JS/WASM code caches, 📎 copies, camera photos). What
 *       "Clear cache" empties.</li>
 *   <li>{@link #sites}: one entry per container folder in {@code app_webview/}, named after its account.</li>
 *   <li>{@link #webview}: the rest of {@code app_webview/} (WebView's settings, its list of containers, safe-browsing
 *       and variation files) and other {@code app_…} folders. The app itself never creates an {@code app_…} folder
 *       ({@code Context.getDir} is not used), so they are WebView's.</li>
 *   <li>{@link #app}: the app's own data: settings ({@code shared_prefs}), saved duck.ai chats ({@code files},
 *       {@code databases}).</li>
 *   <li>{@link #other}: anything else, e.g. Android's {@code code_cache}.</li>
 * </ul>
 * <p>Not counted: the APK itself ("App size" in App info) and downloads, which are saved in the phone's Downloads
 * folder, never in the app's folder (downloads/Downloader).</p>
 *
 * <p>Plain Java ({@link File} + org.json), so StorageReportTest checks it with real folders on the computer. Walking
 * thousands of files takes a moment: call {@link #measure} on a background thread.</p>
 */
public final class StorageReport {

    /** WebView's folder inside the app's data folder (Chromium: {@code DIR_ANDROID_APP_DATA}). */
    static final String WEBVIEW_DIR = "app_webview";
    /** WebView's settings file with the list of containers: {@code {name, path}} entries (Chromium: pref_store). */
    public static final String PREF_STORE = "pref_store";
    /** Folder of WebView's default container (duck.ai, the app's own pages; every account on old WebViews). */
    public static final String DEFAULT_FOLDER = "Default";

    private static final Pattern PROFILE_FOLDER = Pattern.compile("Profile \\d+");
    private static final Set<String> APP_FOLDERS = new HashSet<>(
            java.util.Arrays.asList("shared_prefs", "files", "databases", "no_backup"));

    /** One account container's site data. */
    public static final class Site {
        public final String label;
        public final long bytes;

        Site(String label, long bytes) {
            this.label = label;
            this.bytes = bytes;
        }
    }

    public final long cache;
    public final List<Site> sites;
    public final long webview;
    public final long app;
    public final long other;
    public final long total;

    private StorageReport(long cache, List<Site> sites, long webview, long app, long other) {
        this.cache = cache;
        this.sites = Collections.unmodifiableList(sites);
        this.webview = webview;
        this.app = app;
        this.other = other;
        long sum = cache + webview + app + other;
        for (Site s : sites) {
            sum += s.bytes;
        }
        this.total = sum;
    }

    /**
     * Measures the app's storage. Links are never followed (Android's data folder has a {@code lib} link to the APK's
     * libraries).
     *
     * @param dataDir      the app's data folder ({@code Context.getDataDir()})
     * @param cacheDirs    the cache folders ({@code getCacheDir()}, {@code getExternalCacheDir()}; null entries are
     *                     skipped); one inside {@code dataDir} is counted as cache, not twice
     * @param folderLabels container folder ("Default", "Profile 1") → what to call it; a folder without a label keeps
     *                     its own name
     */
    public static StorageReport measure(File dataDir, List<File> cacheDirs, Map<String, String> folderLabels) {
        long cache = 0;
        Set<String> cachePaths = new HashSet<>();
        for (File dir : cacheDirs) {
            if (dir != null) {
                cache += AppCache.folderSize(dir);
                cachePaths.add(canonical(dir));
            }
        }
        List<Site> sites = new ArrayList<>();
        long webview = 0;
        long app = 0;
        long other = 0;
        File[] children = dataDir == null ? null : dataDir.listFiles();
        if (children != null) {
            for (File child : children) {
                if (AppCache.isLink(child) || cachePaths.contains(canonical(child))) {
                    continue; // a link (lib) or a cache folder (already counted)
                }
                String name = child.getName();
                if (name.equals(WEBVIEW_DIR) && child.isDirectory()) {
                    webview += measureWebView(child, folderLabels, sites);
                } else if (name.startsWith("app_")) {
                    webview += size(child);
                } else if (APP_FOLDERS.contains(name)) {
                    app += size(child);
                } else {
                    other += size(child);
                }
            }
        }
        Collections.sort(sites, (a, b) -> Long.compare(b.bytes, a.bytes)); // biggest first
        return new StorageReport(cache, sites, webview, app, other);
    }

    /** Adds one {@link Site} per container folder; @return the bytes of the rest of {@code app_webview/}. */
    private static long measureWebView(File dir, Map<String, String> folderLabels, List<Site> sites) {
        long rest = 0;
        File[] children = dir.listFiles();
        if (children == null) {
            return 0;
        }
        for (File child : children) {
            if (AppCache.isLink(child)) {
                continue;
            }
            String name = child.getName();
            boolean container = child.isDirectory() && (name.equals(DEFAULT_FOLDER)
                    || PROFILE_FOLDER.matcher(name).matches() || folderLabels.containsKey(name));
            if (container) {
                String label = folderLabels.get(name);
                sites.add(new Site(label != null ? label : name, AppCache.folderSize(child)));
            } else {
                rest += size(child);
            }
        }
        return rest;
    }

    /**
     * Reads WebView's container list from its pref_store JSON: every object with a text {@code name} and a plain
     * folder {@code path} (no separators, no {@code ..}). Searched through the whole file instead of one key path,
     * because the key layout is WebView's own and not a public API.
     *
     * @return folder ("Profile 1") → profile name ("acct_claude"); empty if the text can't be read
     */
    public static Map<String, String> profileFolders(String prefStoreJson) {
        Map<String, String> out = new HashMap<>();
        if (prefStoreJson == null) {
            return out;
        }
        try {
            collect(new JSONObject(prefStoreJson), out, 0);
        } catch (Exception e) {
            out.clear(); // not WebView's JSON (or a newer layout): the report then shows folder names
        }
        return out;
    }

    /**
     * @param folders       folder → profile name ({@link #profileFolders})
     * @param profileLabels profile name → what to show ("acct_claude" → "Claude"; {@link #DEFAULT_FOLDER} → the
     *                      default container's text)
     * @return folder → label: the account's name; "Removed account" for an {@code acct_} container whose account is
     *         gone (web/Profiles.cleanUp deletes it at the next start); else the profile's own name
     */
    public static Map<String, String> labelFolders(Map<String, String> folders, Map<String, String> profileLabels) {
        Map<String, String> out = new HashMap<>();
        for (Map.Entry<String, String> e : folders.entrySet()) {
            String profile = e.getValue();
            String label = profileLabels.get(profile);
            if (label == null) {
                label = profile.startsWith("acct_") ? "Removed account" : profile;
            }
            out.put(e.getKey(), label);
        }
        String defaultLabel = profileLabels.get(DEFAULT_FOLDER);
        if (defaultLabel != null && !out.containsKey(DEFAULT_FOLDER)) {
            out.put(DEFAULT_FOLDER, defaultLabel);
        }
        return out;
    }

    private static void collect(Object node, Map<String, String> out, int depth) {
        if (depth > 8) {
            return; // the real file is shallow; a guard against odd input
        }
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            Object name = o.opt("name");
            Object path = o.opt("path");
            if (name instanceof String && path instanceof String && isPlainFolder((String) path)) {
                out.put((String) path, (String) name);
            }
            for (Iterator<String> it = o.keys(); it.hasNext(); ) {
                collect(o.opt(it.next()), out, depth + 1);
            }
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) {
                collect(a.opt(i), out, depth + 1);
            }
        }
    }

    private static boolean isPlainFolder(String path) {
        return !path.isEmpty() && !path.contains("/") && !path.contains("\\") && !path.equals("..")
                && !path.equals(".");
    }

    /** @return the report for the Settings page: {total, cache, webview, app, other, sites: [{label, bytes}]} */
    public String toJson() {
        try {
            JSONObject o = new JSONObject();
            o.put("total", total);
            o.put("cache", cache);
            o.put("webview", webview);
            o.put("app", app);
            o.put("other", other);
            JSONArray list = new JSONArray();
            for (Site s : sites) {
                list.put(new JSONObject().put("label", s.label).put("bytes", s.bytes));
            }
            o.put("sites", list);
            return o.toString();
        } catch (Exception e) {
            return "{}";
        }
    }

    /** Size of a file, or of a folder with everything in it (links not followed). */
    private static long size(File f) {
        return f.isDirectory() ? AppCache.folderSize(f) : f.length();
    }

    private static String canonical(File f) {
        try {
            return f.getCanonicalPath();
        } catch (Exception e) {
            return f.getAbsolutePath();
        }
    }
}
