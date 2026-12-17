package org.llmcentral.app.storage;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class StorageReportTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static void write(File file, int bytes) throws IOException {
        file.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(new byte[bytes]);
        }
    }

    /** A data folder shaped like the app's on a phone (S1): every byte must land in exactly one group. */
    @Test
    public void everyFolderLandsInItsGroupAndNothingIsCountedTwice() throws IOException {
        File data = tmp.newFolder("data");
        File cache = new File(data, "cache");
        File external = tmp.newFolder("external-cache");
        write(new File(cache, "WebView/Default/HTTP Cache/f_000001"), 1000);
        write(new File(cache, "uploads/1/report.pdf"), 200);
        write(new File(external, "camera_photo_1.jpg"), 300);
        write(new File(data, "app_webview/Default/Local Storage/leveldb/000003.log"), 4000);
        write(new File(data, "app_webview/Default/Cookies"), 50);
        write(new File(data, "app_webview/Profile 1/IndexedDB/https_claude.ai_0.indexeddb.leveldb/000005.ldb"), 20000);
        write(new File(data, "app_webview/Profile 1/Cookies"), 70);
        write(new File(data, "app_webview/Profile 2/Cookies"), 30);
        write(new File(data, "app_webview/pref_store"), 5);
        write(new File(data, "app_webview/variations_seed"), 600);
        write(new File(data, "app_textures/t"), 7);
        write(new File(data, "shared_prefs/duck_assist_prefs.xml"), 400);
        write(new File(data, "files/duck_chats_cache.json"), 800);
        write(new File(data, "databases/chats.db"), 900);
        write(new File(data, "code_cache/x"), 9);

        Map<String, String> labels = new HashMap<>();
        labels.put("Default", "duck.ai and the app's own pages");
        labels.put("Profile 1", "Claude");
        StorageReport r = StorageReport.measure(data, Arrays.asList(cache, external), labels);

        assertEquals(1500, r.cache);
        assertEquals(612, r.webview);        // pref_store + variations_seed + app_textures
        assertEquals(2100, r.app);           // shared_prefs + files + databases
        assertEquals(9, r.other);            // code_cache
        assertEquals(3, r.sites.size());
        assertEquals("Claude", r.sites.get(0).label);  // biggest first
        assertEquals(20070, r.sites.get(0).bytes);
        assertEquals("duck.ai and the app's own pages", r.sites.get(1).label);
        assertEquals(4050, r.sites.get(1).bytes);
        assertEquals("Profile 2", r.sites.get(2).label); // a folder without a label keeps its own name
        assertEquals(1500 + 612 + 2100 + 9 + 20070 + 4050 + 30, r.total);
    }

    @Test
    public void linksAreNeverFollowedAndMissingFoldersCountZero() throws IOException {
        File data = tmp.newFolder("data");
        File outside = tmp.newFolder("outside");
        write(new File(outside, "big"), 5000);
        write(new File(data, "files/a"), 10);
        Files.createSymbolicLink(new File(data, "lib").toPath(), outside.toPath());           // like Android's lib link
        Files.createSymbolicLink(new File(data, "files/link").toPath(), outside.toPath());
        StorageReport r = StorageReport.measure(data, Arrays.asList(new File(data, "cache"), null),
                Collections.emptyMap());
        assertEquals(10, r.total);
        assertEquals(0, r.cache);
        assertTrue(r.sites.isEmpty());
    }

    /** pref_store (S2): WebView's JSON with the profile list; found wherever it sits, not by one key name. */
    @Test
    public void profileFoldersAreReadFromWebViewsPrefStore() {
        String json = "{\"profile\":{\"counter\":2,\"list\":[{\"name\":\"Default\",\"path\":\"Default\"},"
                + "{\"name\":\"acct_claude\",\"path\":\"Profile 1\"},{\"name\":\"acct_x\",\"path\":\"Profile 2\"}]},"
                + "\"other\":[{\"name\":\"not a profile\"},{\"path\":\"../evil\",\"name\":\"bad\"}]}";
        Map<String, String> folders = StorageReport.profileFolders(json);
        assertEquals("Default", folders.get("Default"));
        assertEquals("acct_claude", folders.get("Profile 1"));
        assertEquals("acct_x", folders.get("Profile 2"));
        assertEquals(3, folders.size()); // the path with ".." and the object without a path are ignored
        assertTrue(StorageReport.profileFolders(null).isEmpty());
        assertTrue(StorageReport.profileFolders("not json").isEmpty());
    }

    @Test
    public void foldersGetTheirAccountsNamesAndLeftoversSayRemoved() {
        Map<String, String> folders = new HashMap<>();
        folders.put("Default", "Default");
        folders.put("Profile 1", "acct_claude");
        folders.put("Profile 2", "acct_gone");
        folders.put("Profile 3", "someone_else");
        Map<String, String> accounts = new HashMap<>();
        accounts.put("Default", "duck.ai and the app's own pages");
        accounts.put("acct_claude", "Claude");
        Map<String, String> labels = StorageReport.labelFolders(folders, accounts);
        assertEquals("duck.ai and the app's own pages", labels.get("Default"));
        assertEquals("Claude", labels.get("Profile 1"));
        assertEquals("Removed account", labels.get("Profile 2")); // deleted at the next start (web/Profiles.cleanUp)
        assertEquals("someone_else", labels.get("Profile 3")); // not ours: its profile name says more than the folder
        // pref_store unreadable: the default folder is still named
        assertEquals("duck.ai and the app's own pages",
                StorageReport.labelFolders(Collections.emptyMap(), accounts).get("Default"));
    }

    @Test
    public void jsonForThePageHasEveryGroup() throws Exception {
        File data = tmp.newFolder("data");
        write(new File(data, "app_webview/Profile 1/Cookies"), 70);
        StorageReport r = StorageReport.measure(data, Collections.emptyList(),
                Collections.singletonMap("Profile 1", "Claude \"Work\""));
        JSONObject o = new JSONObject(r.toJson());
        assertEquals(70, o.getLong("total"));
        assertEquals(0, o.getLong("cache"));
        JSONArray sites = o.getJSONArray("sites");
        assertEquals("Claude \"Work\"", sites.getJSONObject(0).getString("label"));
        assertEquals(70, sites.getJSONObject(0).getLong("bytes"));
        assertTrue(o.has("webview") && o.has("app") && o.has("other"));
    }
}
