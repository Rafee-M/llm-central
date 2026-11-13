package org.llmcentral.app.backup;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;
import org.llmcentral.app.BuildConfig;
import org.llmcentral.app.account.Account;
import org.llmcentral.app.account.AccountStore;
import org.llmcentral.app.provider.Providers;
import org.llmcentral.app.scripts.UserScripts;
import org.llmcentral.app.theme.Palettes;
import org.llmcentral.app.web.Profiles;
import org.llmcentral.app.web.Scripts;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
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
 */
public final class SetupBackup {

    private static final String TAG = "SetupBackup";
    /** Request codes for {@code startActivityForResult}: unique within MainActivity (1–3, 124 and 456 are taken). */
    public static final int EXPORT_REQUEST = 7;
    public static final int IMPORT_REQUEST = 8;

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
    }

    private final Context context;
    private final Executor background;
    private final Host host;
    /** The checked file waiting for the user's two answers; null when there's none. */
    private volatile SetupFile.Setup pending;

    public SetupBackup(Context context, Executor background, Host host) {
        this.context = context.getApplicationContext();
        this.background = background;
        this.host = host;
    }

    // ------------------------------------------------------------------ called by the page

    /** Opens the "save as" picker with a suggested name like {@code llmcentral-setup-2026-11-08.json}. */
    @JavascriptInterface
    public void exportSetup() {
        String day = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(new Date());
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, "llmcentral-setup-" + day + ".json");
        start(intent, EXPORT_REQUEST);
    }

    /** Opens the "open file" picker. Any type: some file managers don't label .json files as JSON. */
    @JavascriptInterface
    public void importSetup() {
        pending = null;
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
        pending = null;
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
                // commit(), not apply(): the other screen and the next start must see all of it or none of it.
                if (!editor.commit()) {
                    reply("onSetupImported", false, "Couldn't save the imported setup. Nothing was changed.");
                    return;
                }
                host.afterImport(result.removed, wasOfflineOn);
                Toast.makeText(context, "Setup imported", Toast.LENGTH_SHORT).show();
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
    }

    // ------------------------------------------------------------------ the picker's answer

    /** Called from the screen's {@code onActivityResult}. @return true if it was one of ours */
    public boolean onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != EXPORT_REQUEST && requestCode != IMPORT_REQUEST) {
            return false;
        }
        Uri uri = resultCode == Activity.RESULT_OK && data != null ? data.getData() : null;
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
            SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.ROOT);
            iso.setTimeZone(TimeZone.getTimeZone("UTC"));
            byte[] bytes = SetupFile.export(prefs, BuildConfig.VERSION_NAME, iso.format(new Date()))
                    .getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = openForWriting(uri)) {
                out.write(bytes);
            }
            reply("onSetupExported", true, "Setup saved. It has no logins: keep it to set up the app again.");
        } catch (Exception e) {
            Log.e(TAG, "Export failed", e);
            reply("onSetupExported", false, "Couldn't save the file.");
        }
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
        String text;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in == null) {
                throw new java.io.IOException("no input stream");
            }
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[8192];
            for (int n; (n = in.read(chunk)) > 0; ) {
                buffer.write(chunk, 0, n);
                if (buffer.size() > SetupFile.MAX_BYTES) {
                    reply("onSetupFile", false, "This file is too large to be a setup file.");
                    return;
                }
            }
            text = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            Log.e(TAG, "Couldn't read the file", e);
            reply("onSetupFile", false, "Couldn't open the file.");
            return;
        }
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
                    .put("add", summary(plan(setup, SetupMerge.Mode.ADD)))
                    .put("replace", summary(plan(setup, SetupMerge.Mode.REPLACE)));
            pending = setup;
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

    private static JSONObject summary(SetupMerge.Result r) throws Exception {
        JSONArray removed = new JSONArray();
        for (Account a : r.removed) {
            removed.put(SetupMerge.label(Providers.byId(a.providerId), a.name));
        }
        return new JSONObject()
                .put("added", new JSONArray(r.added))
                .put("alreadyHere", new JSONArray(r.alreadyHere))
                .put("removed", removed)
                .put("notAdded", r.notAdded)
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
                reply(requestCode == EXPORT_REQUEST ? "onSetupExported" : "onSetupFile", false,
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
                Toast.makeText(context, message != null ? message
                        : "Settings was closed. Open Settings → Backup and import again.", Toast.LENGTH_LONG).show();
            }
        });
    }
}
