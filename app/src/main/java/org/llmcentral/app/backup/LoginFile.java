package org.llmcentral.app.backup;

import org.json.JSONArray;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * The encrypted "setup and logins" file and its key (plan {@code docs/superpowers/plans/2026-11-08-setup-export.md} §7).
 *
 * <p><b>Why encrypted:</b> the file holds login cookies. Whoever can read them is signed in to those accounts, so the
 * file is locked with AES-256-GCM. "GCM" also proves the file is unchanged: with a wrong key or a single altered byte
 * opening fails, it never returns garbage. Both come with Android ({@code javax.crypto}), so this costs no library.
 * Docs: https://developer.android.com/reference/javax/crypto/Cipher</p>
 *
 * <p><b>The key</b> is made by the app, never chosen by the user: 64 characters, each picked at random from 34
 * symbols, so about 325 bits of randomness (the AES key itself has 256). Nobody can guess it, which is why no slow
 * "password stretching" (PBKDF2, Argon2) is needed: one HMAC-SHA256 with the file's random salt turns the key text into
 * the 32 AES key bytes (this is HKDF's "extract" step, RFC 5869 §2.2). The app never stores the key.</p>
 *
 * <p><b>File layout</b> (bytes): {@code "llmcentral-logins\n"}, version (1 byte), salt (16), nonce (12), then the
 * encrypted JSON {@code {"setup": {…the setup file…}, "logins": {"accountId": ["cookie line", …]}}} with GCM's 16-byte
 * tag. The header is "additional data": it isn't secret, but changing it makes opening fail too.</p>
 *
 * <p>Plain Java, tested by LoginFileTest.</p>
 */
public final class LoginFile {

    /** Key symbols: capital letters and digits without the look-alikes I, L, O and 0, plus # and = (as Signal's keys). */
    static final String ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ123456789#=";
    public static final int KEY_LENGTH = 64;
    /** Larger files are refused before they are read into memory (100 accounts' cookies are far below this). */
    public static final int MAX_BYTES = 8 * 1024 * 1024;

    private static final byte[] MAGIC = "llmcentral-logins\n".getBytes(StandardCharsets.US_ASCII);
    private static final byte VERSION = 1;
    private static final int SALT_BYTES = 16;
    private static final int NONCE_BYTES = 12; // the nonce size GCM is designed for
    private static final int HEADER_BYTES = MAGIC.length + 1 + SALT_BYTES + NONCE_BYTES;
    private static final int TAG_BITS = 128;

    /** A file that can't be opened; the message is shown to the user. */
    public static final class BadFile extends Exception {
        BadFile(String message) {
            super(message);
        }
    }

    /** What an opened file holds. */
    public static final class Contents {
        /** The setup part: the same text a setup file has ({@link SetupFile#parse} reads it). */
        public final String setupJson;
        /** Account id (as in the setup part) → its cookie lines. */
        public final Map<String, List<String>> logins;

        Contents(String setupJson, Map<String, List<String>> logins) {
            this.setupJson = setupJson;
            this.logins = logins;
        }
    }

    private LoginFile() {
    }

    // ------------------------------------------------------------------ the key

    /** @return a new random key, 64 characters without spaces */
    public static String newKey(SecureRandom random) {
        StringBuilder key = new StringBuilder(KEY_LENGTH);
        for (int i = 0; i < KEY_LENGTH; i++) {
            key.append(ALPHABET.charAt(random.nextInt(ALPHABET.length()))); // nextInt(n) is evenly spread
        }
        return key.toString();
    }

    /** @return the key as 16 groups of four, "GXS2 ZBUQ …", for showing and copying */
    public static String grouped(String key) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < key.length(); i += 4) {
            if (i > 0) {
                out.append(' ');
            }
            out.append(key, i, Math.min(i + 4, key.length()));
        }
        return out.toString();
    }

    /**
     * A key as the user typed or pasted it → the 64 characters, or null if it can't be a key. Spaces, line breaks
     * and dashes are ignored and small letters accepted, so a copied "gxs2 zbuq …" works.
     */
    public static String cleanKey(String typed) {
        if (typed == null) {
            return null;
        }
        String key = typed.replaceAll("[\\s-]", "").toUpperCase(Locale.ROOT);
        if (key.length() != KEY_LENGTH) {
            return null;
        }
        for (int i = 0; i < key.length(); i++) {
            if (ALPHABET.indexOf(key.charAt(i)) < 0) {
                return null;
            }
        }
        return key;
    }

    // ------------------------------------------------------------------ lock and open

    /** @return true if these bytes start like a logins file (else it may be a plain setup file) */
    public static boolean isSealed(byte[] file) {
        return file.length >= MAGIC.length && Arrays.equals(Arrays.copyOf(file, MAGIC.length), MAGIC);
    }

    /** Encrypts {@code plain} with a fresh salt and nonce. @param key a key from {@link #newKey} */
    public static byte[] seal(String key, byte[] plain, SecureRandom random) throws GeneralSecurityException {
        byte[] file = new byte[HEADER_BYTES + plain.length + TAG_BITS / 8];
        System.arraycopy(MAGIC, 0, file, 0, MAGIC.length);
        file[MAGIC.length] = VERSION;
        byte[] salt = new byte[SALT_BYTES];
        byte[] nonce = new byte[NONCE_BYTES];
        random.nextBytes(salt);
        random.nextBytes(nonce);
        System.arraycopy(salt, 0, file, MAGIC.length + 1, SALT_BYTES);
        System.arraycopy(nonce, 0, file, MAGIC.length + 1 + SALT_BYTES, NONCE_BYTES);
        cipher(Cipher.ENCRYPT_MODE, key, file).doFinal(plain, 0, plain.length, file, HEADER_BYTES);
        return file;
    }

    /** Decrypts a file. @param key a cleaned key ({@link #cleanKey}) */
    public static byte[] open(String key, byte[] file) throws BadFile {
        if (!isSealed(file) || file.length < HEADER_BYTES + TAG_BITS / 8) {
            throw new BadFile("This isn’t an LLM Central logins file.");
        }
        if (file[MAGIC.length] != VERSION) {
            throw new BadFile("This file was made by a newer version of LLM Central. Update the app to open it.");
        }
        try {
            return cipher(Cipher.DECRYPT_MODE, key, file).doFinal(file, HEADER_BYTES, file.length - HEADER_BYTES);
        } catch (GeneralSecurityException e) {
            // GCM's check failed: not this file's key, or the file was changed or cut short.
            throw new BadFile("This key doesn’t open the file (or the file is damaged).");
        }
    }

    /** The AES-GCM cipher for a file whose header (magic, version, salt, nonce) is already in {@code file}. */
    private static Cipher cipher(int mode, String key, byte[] file) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(file, MAGIC.length + 1, SALT_BYTES, "HmacSHA256")); // keyed with the salt
        byte[] aesKey = mac.doFinal(key.getBytes(StandardCharsets.US_ASCII));
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(aesKey, "AES"),
                new GCMParameterSpec(TAG_BITS, file, MAGIC.length + 1 + SALT_BYTES, NONCE_BYTES));
        cipher.updateAAD(file, 0, HEADER_BYTES);
        Arrays.fill(aesKey, (byte) 0);
        return cipher;
    }

    // ------------------------------------------------------------------ what is inside

    /** @return the text to encrypt: the setup file plus each account's cookie lines */
    public static String pack(String setupJson, Map<String, List<String>> logins) throws Exception {
        JSONObject all = new JSONObject();
        for (Map.Entry<String, List<String>> e : logins.entrySet()) {
            all.put(e.getKey(), new JSONArray(e.getValue()));
        }
        return new JSONObject().put("setup", new JSONObject(setupJson)).put("logins", all).toString();
    }

    /** Reads a decrypted file. Only text lines are kept; whether a line is a usable cookie is checked on import. */
    public static Contents unpack(String text) throws BadFile {
        try {
            JSONObject root = new JSONObject(text);
            Map<String, List<String>> logins = new LinkedHashMap<>();
            JSONObject all = root.optJSONObject("logins");
            if (all != null) {
                for (Iterator<String> it = all.keys(); it.hasNext(); ) {
                    String id = it.next();
                    JSONArray lines = all.optJSONArray(id);
                    List<String> list = new ArrayList<>();
                    for (int i = 0; lines != null && i < lines.length(); i++) {
                        if (lines.opt(i) instanceof String) {
                            list.add((String) lines.opt(i));
                        }
                    }
                    if (!list.isEmpty()) {
                        logins.put(id, list);
                    }
                }
            }
            return new Contents(root.getJSONObject("setup").toString(), logins);
        } catch (Exception e) {
            throw new BadFile("Couldn’t read this logins file.");
        }
    }
}
