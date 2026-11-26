package org.llmcentral.app.backup;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.PersistableBundle;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.llmcentral.app.BuildConfig;
import org.llmcentral.app.account.Account;
import org.llmcentral.app.account.AccountStore;
import org.llmcentral.app.account.SignOuts;
import org.llmcentral.app.provider.Providers;
import org.llmcentral.app.scripts.UserScripts;
import org.llmcentral.app.theme.Palettes;
import org.llmcentral.app.web.Profiles;
import org.llmcentral.app.web.Scripts;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.Executor;

/**
 * Settings → Backup: "Export setup" and "Import setup" (plan {@code docs/superpowers/plans/2026-11-08-setup-export.md}).
 * Added to the settings WebView as {@code AndroidBackup} (a local page only; see AccountsBridge for how bridges work).
 *
 * <p><b>Files without a storage permission:</b> both buttons open Android's own file picker (the Storage Access
 * Framework): {@code ACTION_CREATE_DOCUMENT} lets the user choose where to save, {@code ACTION_OPEN_DOCUMENT} which
 * file to open. The app only gets access to that one file, so it needs no permission.
 * Docs: https://developer.android.com/training/data-storage/shared/documents-files</p>
 *
 * <p><b>The flow:</b> the page calls {@link #exportSetup()} / {@link #importSetup()}; the picker's answer arrives in
 * the screen's {@code onActivityResult}, which hands it to {@link #onActivityResult}. Reading and writing run on the
 * background thread; the page hears back through {@code window.onSetupExported(json)} and
 * {@code window.onSetupFile(json)}. An import is only <i>looked at</i> then: the page shows what Add and Replace would
 * do, asks twice, and only {@link #applyImport} changes anything.</p>
 *
 * <p><b>Setup and logins</b> (plan §7): "Export setup and logins" first shows a key made by the app
 * ({@link #newLoginKey}; the user copies it or saves it to the password manager), then writes one encrypted file
 * ({@link LoginFile}) holding the setup and every account's login cookies ({@link LoginJar}). "Import setup"
 * recognises such a file, asks for the key ({@link #openLogins}) and then goes on exactly like a setup import; the
 * cookies are put into the accounts {@link SetupMerge.Result#loginTargets} names. The key is only kept in memory
 * between the two steps of an export and is never written anywhere by the app.</p>
 */
public final class SetupBackup {

    private static final String TAG = "SetupBackup";
    /** Request codes for {@code startActivityForResult}: unique within MainActivity (1–3, 124 and 456 are taken). */
    public static final int EXPORT_REQUEST = 7;
    public static final int IMPORT_REQUEST = 8;
    public static final int EXPORT_LOGINS_REQUEST = 9;
    /** If WebView never reports that a container was emptied, the import finishes anyway after this long. */
    private static final long RESTORE_TIMEOUT_MS = 5000;

    /** What the bridge needs from the screen (implemented by MainActivity). */
    public interface Host {
        Activity activity();

        SharedPreferences prefs();

        /** This screen's account list. */
        AccountStore accounts();

        /** Main thread: run a line of JavaScript in the settings page. @return false if no settings page is open */
        boolean sendToPage(String script);

        /**
         * Main thread: the new settings and accounts were saved. Close the removed accounts' tabs and delete their
         * data, make this screen follow every changed setting, and close Settings.
         *
         * @param wasOfflineOn "Offline chats" before the import (off now = its saved chats must be deleted)
         */
        void afterImport(List<Account> removed, boolean wasOfflineOn);

        /** Main thread: no screenshots of the Settings window (and blank in Recents) while a key is on screen. */
        void secure(boolean on);

        /** Main thread: close this screen's tab of the account; it is about to get other logins. */
        void closeTab(String accountId);
    }

    private final Context context;
    private final Executor background;
    private final Host host;
    /** The checked file waiting for the user's two answers; null when there's none. */
    private volatile SetupFile.Setup pending;
    /** With {@link #pending}: the logins from an opened logins file (account id in the file → cookie lines), or null. */
    private volatile Map<String, List<String>> pendingLogins;
    /** A chosen logins file, still locked, waiting for its key; null when there's none. */
    private volatile byte[] pendingSealed;
    /** The key shown for an export that hasn't been written yet; null when there's none. Never saved by the app. */
    private volatile String pendingKey;

    public SetupBackup(Context context, Executor background, Host host) {
        this.context = context.getApplicationContext();
        this.background = background;
        this.host = host;
    }

    // ------------------------------------------------------------------ called by the page

    /** Opens the "save as" picker with a suggested name like {@code llmcentral-setup-2026-11-08.json}. */
    @JavascriptInterface
    public void exportSetup() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, "llmcentral-setup-" + today() + ".json");
        start(intent, EXPORT_REQUEST);
    }

    /**
     * First step of "Export setup and logins": makes the key and returns it for showing, as 16 groups of four.
     *
     * @return "" if this phone's WebView can't export logins (it is too old to report cookie details)
     */
    @JavascriptInterface
    public String newLoginKey() {
        if (!LoginJar.canRead()) {
            return "";
        }
        String key = LoginFile.newKey(new SecureRandom());
        pendingKey = key;
        host.activity().runOnUiThread(() -> host.secure(true));
        return LoginFile.grouped(key);
    }

    /** @return true if "Save to password manager" / "From password manager" can be offered (Android 14+) */
    @JavascriptInterface
    public boolean hasKeyVault() {
        return KeyVault.isAvailable();
    }

    /** Copies the key shown. The clipboard entry is marked sensitive, so Android 13+ hides it in its preview. */
    @JavascriptInterface
    public void copyLoginKey() {
        String key = pendingKey;
        if (key == null) {
            return;
        }
        host.activity().runOnUiThread(() -> {
            ClipData clip = ClipData.newPlainText("LLM Central backup key", LoginFile.grouped(key));
            PersistableBundle extras = new PersistableBundle();
            extras.putBoolean("android.content.extra.IS_SENSITIVE", true); // ClipDescription.EXTRA_IS_SENSITIVE (API 33)
            clip.getDescription().setExtras(extras);
            ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(clip);
            }
        });
    }

    /** Hands the key shown to Android's password manager sheet ({@link KeyVault}); answers {@code onLoginKeySaved}. */
    @JavascriptInterface
    public void saveLoginKey() {
        String key = pendingKey;
        if (key == null) {
            return;
        }
        host.activity().runOnUiThread(() -> KeyVault.save(host.activity(), "LLM Central backup key " + today(),
                LoginFile.grouped(key), (saved, error) -> reply("onLoginKeySaved", saved != null,
                        saved != null ? "Key saved to your password manager." : error)));
    }

    /** The user has the key: opens the "save as" picker for the encrypted file. */
    @JavascriptInterface
    public void exportLogins() {
        host.activity().runOnUiThread(() -> host.secure(false));
        if (pendingKey == null) {
            reply("onSetupExported", false, "Please start the export again.");
            return;
        }
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/octet-stream")
                .putExtra(Intent.EXTRA_TITLE, "llmcentral-logins-" + today() + ".llmc");
        start(intent, EXPORT_LOGINS_REQUEST);
    }

    /** The user closed the key prompt without exporting: the key is forgotten. */
    @JavascriptInterface
    public void cancelLoginExport() {
        pendingKey = null;
        host.activity().runOnUiThread(() -> host.secure(false));
    }

    /** Import: lets the user pick the saved key in the password manager; answers {@code onLoginKeyFetched}. */
    @JavascriptInterface
    public void fetchLoginKey() {
        host.activity().runOnUiThread(() -> KeyVault.get(host.activity(), (key, error) -> {
            try {
                send("onLoginKeyFetched", new JSONObject().put("ok", key != null).put("key", key == null ? "" : key),
                        error);
            } catch (Exception e) {
                Log.e(TAG, "Couldn't answer the page", e);
            }
        }));
    }

    /**
     * Import: the user entered the key for the chosen logins file. A wrong key answers {@code onLoginsKey} (the
     * prompt stays); the right one goes on like a setup file ({@code onSetupFile}).
     */
    @JavascriptInterface
    public void openLogins(String typedKey) {
        byte[] sealed = pendingSealed;
        String key = LoginFile.cleanKey(typedKey);
        if (sealed == null) {
            reply("onLoginsKey", false, "Please choose the file again.");
            return;
        }
        if (key == null) {
            reply("onLoginsKey", false, "A key has 64 characters: letters, digits, # and =. Something is missing or mistyped.");
            return;
        }
        background.execute(() -> {
            LoginFile.Contents contents;
            try {
                byte[] plain = LoginFile.open(key, sealed);
                contents = LoginFile.unpack(new String(plain, StandardCharsets.UTF_8));
                Arrays.fill(plain, (byte) 0);
            } catch (LoginFile.BadFile e) {
                reply("onLoginsKey", false, e.getMessage());
                return;
            }
            pendingSealed = null;
            host.activity().runOnUiThread(() -> host.secure(false));
            check(contents.setupJson, contents.logins);
        });
    }

    /** Opens the "open file" picker. Any type: some file managers don't label .json files as JSON. */
    @JavascriptInterface
    public void importSetup() {
        pending = null;
        pendingLogins = null;
        pendingSealed = null;
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*");
        start(intent, IMPORT_REQUEST);
    }

    /**
     * The user answered both prompts. Works the import out again from this moment's setup (the other screen may have
     * changed something since the summary) and applies it.
     *
     * @param mode "add" or "replace"
     */
    @JavascriptInterface
    public void applyImport(String mode) {
        SetupFile.Setup setup = pending;
        Map<String, List<String>> logins = pendingLogins;
        pending = null;
        pendingLogins = null;
        SetupMerge.Mode chosen = "replace".equals(mode) ? SetupMerge.Mode.REPLACE
                : "add".equals(mode) ? SetupMerge.Mode.ADD : null;
        if (setup == null || chosen == null) {
            reply("onSetupImported", false, "Nothing to import. Please choose the file again.");
            return;
        }
        // Main thread: the screen's account list and tabs are only changed there, so nothing changes in between.
        host.activity().runOnUiThread(() -> {
            try {
                SharedPreferences prefs = host.prefs();
                boolean wasOfflineOn = prefs.getBoolean("offline_chats", false);
                SetupMerge.Result result = plan(setup, chosen);
                SharedPreferences.Editor editor = prefs.edit();
                for (Map.Entry<String, Object> e : result.writes.entrySet()) {
                    Object v = e.getValue();
                    if (v instanceof Boolean) {
                        editor.putBoolean(e.getKey(), (Boolean) v);
                    } else if (v instanceof Integer) {
                        editor.putInt(e.getKey(), (Integer) v);
                    } else if (v instanceof String) {
                        editor.putString(e.getKey(), (String) v);
                    }
                }
                // Logins: which accounts of the NEW list get cookie lines from the file (SetupMerge decides who).
                List<Account> receivers = new ArrayList<>();
                List<List<String>> theirLines = new ArrayList<>();
                if (logins != null) {
                    AccountStore after = AccountStore.fromJson((String) result.writes.get(AccountStore.PREF_KEY));
                    // The app's other screen closes its tabs of these accounts when it comes back (account/SignOuts).
                    String signOuts = prefs.getString(SignOuts.PREF, null);
                    long now = System.currentTimeMillis();
                    for (Map.Entry<String, String> e : result.loginTargets.entrySet()) {
                        Account account = after.find(e.getValue());
                        List<String> lines = logins.get(e.getKey());
                        if (account != null && lines != null) {
                            receivers.add(account);
                            theirLines.add(lines);
                            signOuts = SignOuts.record(signOuts, account.id, now);
                        }
                    }
                    if (!receivers.isEmpty()) {
                        editor.putString(SignOuts.PREF, signOuts);
                    }
                }
                // commit(), not apply(): the other screen and the next start must see all of it or none of it.
                if (!editor.commit()) {
                    reply("onSetupImported", false, "Couldn't save the imported setup. Nothing was changed.");
                    return;
                }
                boolean[] finished = {false};
                Runnable finish = () -> {
                    if (finished[0]) {
                        return; // already done (the last account, or the time limit below: whichever came first)
                    }
                    finished[0] = true;
                    try {
                        host.afterImport(result.removed, wasOfflineOn);
                        Toast.makeText(context, receivers.isEmpty() ? "Setup imported" : "Setup and logins imported",
                                Toast.LENGTH_SHORT).show();
                    } catch (Exception e) {
                        // May run from a WebView callback, outside the try block around this code.
                        Log.e(TAG, "Import: the screen couldn't follow", e);
                        reply("onSetupImported", false, "Imported, but the screen couldn't refresh. Close and reopen the app.");
                    }
                };
                if (receivers.isEmpty()) {
                    finish.run();
                    return;
                }
                // Cookies go in while Settings still covers the screen, so no tab can load half-way through:
                // close the tabs, empty and fill each container (WebView works in the background), then finish.
                int[] left = {receivers.size()};
                Runnable one = () -> {
                    if (--left[0] == 0) {
                        finish.run();
                    }
                };
                for (int i = 0; i < receivers.size(); i++) {
                    try {
                        host.closeTab(receivers.get(i).id);
                        LoginJar.restore(receivers.get(i), theirLines.get(i), one);
                    } catch (RuntimeException e) {
                        // The setup is already saved: one account without its logins must not stop the rest.
                        Log.e(TAG, "Couldn't restore an account's logins", e);
                        one.run();
                    }
                }
                new Handler(Looper.getMainLooper()).postDelayed(finish, RESTORE_TIMEOUT_MS);
            } catch (Exception e) {
                Log.e(TAG, "Import failed", e);
                reply("onSetupImported", false, "Couldn't import the setup.");
            }
        });
    }

    /** The user cancelled one of the prompts. */
    @JavascriptInterface
    public void cancelImport() {
        pending = null;
        pendingLogins = null;
        pendingSealed = null;
        pendingKey = null;
        host.activity().runOnUiThread(() -> host.secure(false));
    }

    // ------------------------------------------------------------------ the picker's answer

    /** Called from the screen's {@code onActivityResult}. @return true if it was one of ours */
    public boolean onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != EXPORT_REQUEST && requestCode != IMPORT_REQUEST && requestCode != EXPORT_LOGINS_REQUEST) {
            return false;
        }
        Uri uri = resultCode == Activity.RESULT_OK && data != null ? data.getData() : null;
        if (requestCode == EXPORT_LOGINS_REQUEST) {
            String key = pendingKey;
            pendingKey = null; // used once; a new export makes a new key
            if (key == null || uri == null) {
                reply("onSetupExported", false, uri == null
                        ? "Nothing was saved. The key shown is not used: export again for a new one."
                        : "Please start the export again.");
                return true;
            }
            Map<String, ?> prefs = host.prefs().getAll();
            Map<String, List<String>> logins = LoginJar.read(host.accounts().all()); // main thread (WebView profiles)
            background.execute(() -> writeLogins(uri, prefs, logins, key));
            return true;
        }
        if (uri == null) {
            return true; // the user closed the picker: nothing to say
        }
        if (requestCode == EXPORT_REQUEST) {
            Map<String, ?> prefs = host.prefs().getAll(); // a copy, taken now
            background.execute(() -> write(uri, prefs));
        } else {
            background.execute(() -> read(uri));
        }
        return true;
    }

    private void write(Uri uri, Map<String, ?> prefs) {
        try {
            byte[] bytes = setupJson(prefs).getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = openForWriting(uri)) {
                out.write(bytes);
            }
            reply("onSetupExported", true, "Setup saved. It has no logins: keep it to set up the app again.");
        } catch (Exception e) {
            Log.e(TAG, "Export failed", e);
            reply("onSetupExported", false, "Couldn't save the file.");
        }
    }

    /** Writes the encrypted file: the setup plus every account's login cookies, locked with {@code key}. */
    private void writeLogins(Uri uri, Map<String, ?> prefs, Map<String, List<String>> logins, String key) {
        try {
            byte[] plain = LoginFile.pack(setupJson(prefs), logins).getBytes(StandardCharsets.UTF_8);
            byte[] file = LoginFile.seal(key, plain, new SecureRandom());
            Arrays.fill(plain, (byte) 0); // the readable copy isn't needed any more
            try (OutputStream out = openForWriting(uri)) {
                out.write(file);
            }
            reply("onSetupExported", true, "Saved with the logins of " + logins.size()
                    + (logins.size() == 1 ? " account" : " accounts") + ". Only your key opens this file.");
        } catch (Exception e) {
            Log.e(TAG, "Login export failed", e);
            reply("onSetupExported", false, "Couldn't save the file.");
        }
    }

    /** The setup file's text for these settings, stamped with the app version and the time now (UTC). */
    private static String setupJson(Map<String, ?> prefs) throws Exception {
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        return SetupFile.export(prefs, BuildConfig.VERSION_NAME, iso.format(new Date()));
    }

    private static String today() {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
    }

    /** The picked file, emptied first ("wt"; "t" = truncate an older, longer file), or plain "w" where unsupported. */
    private OutputStream openForWriting(Uri uri) throws java.io.IOException {
        OutputStream out;
        try {
            out = context.getContentResolver().openOutputStream(uri, "wt");
        } catch (IllegalArgumentException | java.io.FileNotFoundException e) {
            out = context.getContentResolver().openOutputStream(uri, "w");
        }
        if (out == null) {
            throw new java.io.IOException("no output stream");
        }
        return out;
    }

    private void read(Uri uri) {
        byte[] bytes;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) {
                throw new java.io.IOException("no input stream");
            }
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            for (int n; (n = in.read(chunk)) > 0; ) {
                buffer.write(chunk, 0, n);
                if (buffer.size() > LoginFile.MAX_BYTES) {
                    reply("onSetupFile", false, "This file is too large to be a setup file.");
                    return;
                }
            }
            bytes = buffer.toByteArray();
        } catch (Exception e) {
            Log.e(TAG, "Couldn't read the file", e);
            reply("onSetupFile", false, "Couldn't open the file.");
            return;
        }
        if (LoginFile.isSealed(bytes)) {
            // Setup and logins, encrypted: the page asks for the key, then openLogins goes on.
            pendingSealed = bytes;
            host.activity().runOnUiThread(() -> host.secure(true));
            try {
                send("onLoginsFile", new JSONObject().put("ok", true), null);
            } catch (Exception e) {
                Log.e(TAG, "Couldn't answer the page", e);
            }
            return;
        }
        if (bytes.length > SetupFile.MAX_BYTES) {
            reply("onSetupFile", false, "This file is too large to be a setup file.");
            return;
        }
        check(new String(bytes, StandardCharsets.UTF_8), null);
    }

    /**
     * Checks a setup file's text and tells the page what importing it would do.
     *
     * @param logins the cookie lines that came with it (a logins file), or null for a plain setup file
     */
    private void check(String text, Map<String, List<String>> logins) {
        try {
            SetupFile.Setup setup = SetupFile.parse(text, paletteIds());
            // Summaries of both choices, so the prompts can say exactly what each one does.
            JSONObject json = new JSONObject()
                    .put("ok", true)
                    .put("app", setup.appVersion)
                    .put("exported", setup.exported)
                    .put("accounts", setup.accounts.size())
                    .put("scripts", setup.userScripts == null ? 0 : setup.userScripts.length())
                    .put("skipped", setup.skipped)
                    .put("logins", logins != null)
                    .put("add", summary(plan(setup, SetupMerge.Mode.ADD), logins))
                    .put("replace", summary(plan(setup, SetupMerge.Mode.REPLACE), logins));
            pending = setup;
            pendingLogins = logins;
            send("onSetupFile", json, null);
        } catch (SetupFile.BadFile e) {
            reply("onSetupFile", false, e.getMessage());
        } catch (Exception e) {
            Log.e(TAG, "Couldn't check the file", e);
            reply("onSetupFile", false, "Couldn't read this setup file.");
        }
    }

    // ------------------------------------------------------------------ helpers

    /** Works out an import against this phone's current setup. */
    private SetupMerge.Result plan(SetupFile.Setup setup, SetupMerge.Mode mode) {
        SharedPreferences prefs = host.prefs();
        String scripts = prefs.getString(UserScripts.PREF, null);
        if (scripts == null) {
            // Never saved: the scripts screen shows the built-in example, so that's this phone's list.
            scripts = UserScripts.defaultList(Scripts.get(context, Scripts.USER_SCRIPT_SAMPLE));
        }
        return SetupMerge.plan(setup, host.accounts(), prefs.getAll(), scripts, mode, Profiles.isSupported(),
                AccountStore::newId);
    }

    private static JSONObject summary(SetupMerge.Result r, Map<String, List<String>> logins) throws Exception {
        int withLogins = 0; // accounts that would get logins from the file
        for (String fileId : r.loginTargets.keySet()) {
            if (logins != null && logins.containsKey(fileId)) {
                withLogins++;
            }
        }
        JSONArray removed = new JSONArray();
        for (Account a : r.removed) {
            removed.put(SetupMerge.label(Providers.byId(a.providerId), a.name));
        }
        return new JSONObject()
                .put("added", new JSONArray(r.added))
                .put("alreadyHere", new JSONArray(r.alreadyHere))
                .put("removed", removed)
                .put("notAdded", r.notAdded)
                .put("logins", withLogins)
                .put("scriptsImported", r.scriptsImported)
                .put("scriptsOff", r.scriptsSwitchedOff);
    }

    private Set<String> paletteIds() {
        Set<String> ids = new HashSet<>();
        for (Palettes.Palette p : Palettes.all(context)) {
            ids.add(p.id);
        }
        return ids;
    }

    private void start(Intent intent, int requestCode) {
        host.activity().runOnUiThread(() -> {
            try {
                host.activity().startActivityForResult(intent, requestCode);
            } catch (ActivityNotFoundException e) {
                // A phone without a file picker (rare; e.g. some TV or work profiles).
                reply(requestCode == IMPORT_REQUEST ? "onSetupFile" : "onSetupExported", false,
                        "This phone has no file picker.");
            }
        });
    }

    private void reply(String callback, boolean ok, String message) {
        try {
            send(callback, new JSONObject().put("ok", ok), message);
        } catch (Exception e) {
            Log.e(TAG, "Couldn't answer the page", e);
        }
    }

    /** Hands the answer to the page; with no settings page open (e.g. the screen was rebuilt) a toast says it. */
    private void send(String callback, JSONObject json, String message) throws Exception {
        if (message != null) {
            json.put("message", message);
        }
        // Quoted as a JS string and parsed by the page: never pasted into the script as code (CLAUDE.md §7).
        String script = "window." + callback + " && " + callback + "(" + JSONObject.quote(json.toString()) + ")";
        host.activity().runOnUiThread(() -> {
            if (!host.sendToPage(script)) {
                // The prompts live in the settings page: without it an import can't go on.
                pending = null;
                pendingLogins = null;
                pendingSealed = null;
                Toast.makeText(context, message != null ? message
                        : "Settings was closed. Open Settings → Backup and import again.", Toast.LENGTH_LONG).show();
            }
        });
    }
}
