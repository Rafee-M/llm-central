package org.llmcentral.app.storage;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.IntConsumer;

import org.json.JSONObject;

/**
 * What the Settings page's "Clear cache" row (Data &amp; tools) can ask the app to do (round 6).
 * Added to the settings WebView as {@code AndroidStorage} (a local page only; see AccountsBridge for
 * how these bridges work).
 *
 * <p>The methods return at once and answer later by calling {@code window.onCacheSize(bytes)} or
 * {@code window.onStorageReport(json)} in the page: measuring walks through thousands of files, which must not
 * freeze the page.</p>
 */
public final class StorageBridge {

    /** Wait before measuring again after clearing: WebView deletes its cache in the background. */
    static final long MEASURE_AFTER_CLEAR_MS = 1500;

    /** What the bridge needs from the screen (implemented by MainActivity). */
    public interface Host {
        void runOnUiThread(Runnable action);

        /** Main thread: empty the HTTP cache of every account (open tabs and closed ones). */
        void clearWebViewCaches();

        /** Main thread: files in the cache folder that are still needed (e.g. a shared file). */
        Set<String> filesInUse();

        /** Main thread: run a line of JavaScript in the settings page. */
        void sendToPage(String script);

        /**
         * Main thread: profile name → what Settings calls it, for "Storage used" ({@link StorageReport#labelFolders}):
         * {@code acct_<id>} → the account's name, {@link StorageReport#DEFAULT_FOLDER} → the default container's text.
         */
        Map<String, String> profileLabels();

        /**
         * Main thread: "Delete site data, keep logins" ({@link SiteDataCleaner}); {@code done} gets the number of
         * accounts cleaned, on the main thread.
         */
        void deleteSiteData(IntConsumer done);
    }

    private final Context context;
    private final Executor background;
    private final Host host;
    private final Handler main = new Handler(Looper.getMainLooper());

    public StorageBridge(Context context, Executor background, Host host) {
        this.context = context.getApplicationContext();
        this.background = background;
        this.host = host;
    }

    /** Measures the cache folders; the page gets {@code onCacheSize(bytes)}. */
    @JavascriptInterface
    public void measureCache() {
        background.execute(() -> {
            long bytes = AppCache.sizeBytes(context);
            host.runOnUiThread(() -> host.sendToPage("window.onCacheSize && onCacheSize(" + bytes + ")"));
        });
    }

    /**
     * Measures where the app's storage goes (Settings → "Storage used", {@link StorageReport}); the page gets
     * {@code onStorageReport(jsonText)}. Labels are read on the main thread (the account list lives there), the
     * folders are walked in the background.
     */
    @JavascriptInterface
    public void measureStorage() {
        host.runOnUiThread(() -> {
            Map<String, String> labels = host.profileLabels();
            background.execute(() -> {
                File data = context.getDataDir();
                String prefStore = readText(new File(new File(data, StorageReport.WEBVIEW_DIR), StorageReport.PREF_STORE));
                Map<String, String> folders = StorageReport.labelFolders(StorageReport.profileFolders(prefStore), labels);
                String json = StorageReport.measure(data,
                        Arrays.asList(context.getCacheDir(), context.getExternalCacheDir()), folders).toJson();
                host.runOnUiThread(() -> host.sendToPage(
                        "window.onStorageReport && onStorageReport(" + JSONObject.quote(json) + ")"));
            });
        });
    }

    /** @return true if this phone's WebView can delete site data and keep the logins ({@link SiteDataCleaner}) */
    @JavascriptInterface
    public boolean canDeleteSiteData() {
        return SiteDataCleaner.isSupported();
    }

    /**
     * Deletes every account's site data except its login cookies (never duck.ai); the page gets
     * {@code onSiteDataDeleted(accounts)}, then fresh sizes.
     */
    @JavascriptInterface
    public void deleteSiteData() {
        host.runOnUiThread(() -> host.deleteSiteData(count -> {
            host.sendToPage("window.onSiteDataDeleted && onSiteDataDeleted(" + count + ")");
            main.postDelayed(() -> {
                measureCache();
                measureStorage();
            }, MEASURE_AFTER_CLEAR_MS);
        }));
    }

    /** @return the file's text, or null if it can't be read (WebView not started yet, or another layout) */
    private static String readText(File file) {
        if (file.length() > 1024 * 1024) {
            return null; // the real file is a few KB
        }
        // (java.nio.file.Files needs Android 8; minSdk is 7.0.)
        try (InputStream in = new FileInputStream(file)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) > 0; ) {
                out.write(buffer, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Clears every account's website cache and the app's temporary files. Logins, accounts,
     * settings and saved chats are not touched. The page gets the new size afterwards.
     */
    @JavascriptInterface
    public void clearCache() {
        host.runOnUiThread(() -> {
            clearAll(context, background, host);
            main.postDelayed(() -> {
                measureCache();
                measureStorage();
            }, MEASURE_AFTER_CLEAR_MS);
        });
    }

    /**
     * The clearing itself, shared by this Settings row and the account menu's "Clear cache" icon
     * (ui/SwitcherPopup), so both always do exactly the same: every account's website cache (open
     * tabs and closed accounts), then the app's temporary files on a background thread, keeping the
     * ones still in use (e.g. a file being uploaded). Call on the main thread.
     */
    public static void clearAll(Context context, Executor background, Host host) {
        host.clearWebViewCaches();
        Set<String> keep = host.filesInUse();
        Context app = context.getApplicationContext();
        background.execute(() -> AppCache.deleteTempFiles(app, 0, keep));
    }
}
