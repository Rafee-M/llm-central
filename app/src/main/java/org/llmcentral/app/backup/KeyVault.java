package org.llmcentral.app.backup;

import android.app.Activity;
import android.credentials.CreateCredentialException;
import android.credentials.CreateCredentialRequest;
import android.credentials.CreateCredentialResponse;
import android.credentials.Credential;
import android.credentials.CredentialManager;
import android.credentials.CredentialOption;
import android.credentials.GetCredentialException;
import android.credentials.GetCredentialRequest;
import android.credentials.GetCredentialResponse;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Bundle;
import android.os.OutcomeReceiver;

import org.llmcentral.app.R;

import java.util.ArrayList;

/**
 * Saves the backup key in the phone's password manager and asks for it back, with Android's own
 * <b>Credential Manager</b> (Android 14+): the system shows its sheet ("Save password to …?" / "Use your saved
 * password?") and hands the request to whichever password manager the user set up (Google Password Manager,
 * Bitwarden, …). The app never talks to a password manager itself.
 * Docs: https://developer.android.com/reference/android/credentials/CredentialManager
 *
 * <p><b>Why no library:</b> Google's Jetpack library {@code androidx.credentials} is the usual way to do this, but on
 * Android 14+ it only fills in the framework classes used below. The bundle keys here are the ones that library
 * sends (read from its 1.5.0 sources: {@code CreatePasswordRequest}, {@code GetPasswordOption},
 * {@code PasswordCredential}), which is what password managers expect. Below Android 14 there is no such system
 * call ({@link #isAvailable} is false and Settings offers only Copy / paste).</p>
 *
 * <p>Not verifiable in the build sandbox: how each password manager answers. Every failure ends in a message, never
 * a crash.</p>
 */
public final class KeyVault {

    private static final String TYPE_PASSWORD = "android.credentials.TYPE_PASSWORD_CREDENTIAL";
    private static final String KEY_ID = "androidx.credentials.BUNDLE_KEY_ID";
    private static final String KEY_PASSWORD = "androidx.credentials.BUNDLE_KEY_PASSWORD";
    private static final String KEY_AUTO_SELECT = "androidx.credentials.BUNDLE_KEY_IS_AUTO_SELECT_ALLOWED";
    private static final String KEY_IMMEDIATE = "androidx.credentials.BUNDLE_KEY_PREFER_IMMEDIATELY_AVAILABLE_CREDENTIALS";
    private static final String KEY_DISPLAY_INFO = "androidx.credentials.BUNDLE_KEY_REQUEST_DISPLAY_INFO";
    private static final String KEY_USER_ID = "androidx.credentials.BUNDLE_KEY_USER_ID";
    private static final String KEY_TYPE_ICON = "androidx.credentials.BUNDLE_KEY_CREDENTIAL_TYPE_ICON";
    private static final String KEY_ALLOWED_USER_IDS = "androidx.credentials.BUNDLE_KEY_ALLOWED_USER_IDS";
    private static final String KEY_TYPE_PRIORITY = "androidx.credentials.BUNDLE_KEY_TYPE_PRIORITY_VALUE";
    private static final String KEY_IDENTITY_DOC_UI = "androidx.credentials.BUNDLE_KEY_PREFER_IDENTITY_DOC_UI";
    private static final int PRIORITY_PASSWORD = 1000; // CredentialOption.PRIORITY_PASSWORD_OR_SIMILAR

    /** The answer, on the main thread: {@code value} is the key (get) or "" (saved); null = it didn't work. */
    public interface Callback {
        void done(String value, String error);
    }

    private KeyVault() {
    }

    /** @return true on Android 14+ (API 34), where the system call exists */
    public static boolean isAvailable() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE;
    }

    /** Asks the password manager to save {@code key} under {@code name} (shown as the user name of the entry). */
    public static void save(Activity activity, String name, String key, Callback callback) {
        // Written out (not isAvailable()) so Android's lint tool sees that the calls below need Android 14.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            callback.done(null, "This needs Android 14 or newer. Copy the key instead.");
            return;
        }
        CredentialManager manager = activity.getSystemService(CredentialManager.class);
        if (manager == null) {
            callback.done(null, "This phone has no password manager connection. Copy the key instead.");
            return;
        }
        Bundle display = new Bundle();
        display.putCharSequence(KEY_USER_ID, name);
        display.putParcelable(KEY_TYPE_ICON, Icon.createWithResource(activity, R.drawable.ic_settings));
        Bundle data = new Bundle();
        data.putString(KEY_ID, name);
        data.putString(KEY_PASSWORD, key);
        data.putBoolean(KEY_AUTO_SELECT, false);
        data.putBoolean(KEY_IMMEDIATE, false);
        data.putBundle(KEY_DISPLAY_INFO, display);
        Bundle query = new Bundle(); // what password managers see before the user picks one: never the key
        query.putBoolean(KEY_AUTO_SELECT, false);
        CreateCredentialRequest request = new CreateCredentialRequest.Builder(TYPE_PASSWORD, data, query)
                .setAlwaysSendAppInfoToProvider(true)
                .build();
        manager.createCredential(activity, request, null, activity.getMainExecutor(),
                new OutcomeReceiver<CreateCredentialResponse, CreateCredentialException>() {
                    @Override
                    public void onResult(CreateCredentialResponse response) {
                        callback.done("", null);
                    }

                    @Override
                    public void onError(CreateCredentialException e) {
                        callback.done(null, CreateCredentialException.TYPE_USER_CANCELED.equals(e.getType())
                                ? "Not saved." : "Couldn’t save to a password manager. Copy the key instead.");
                    }
                });
    }

    /** Lets the user pick a saved password of this app; the callback gets its text. */
    public static void get(Activity activity, Callback callback) {
        // Written out (not isAvailable()) so Android's lint tool sees that the calls below need Android 14.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            callback.done(null, "This needs Android 14 or newer. Paste the key instead.");
            return;
        }
        CredentialManager manager = activity.getSystemService(CredentialManager.class);
        if (manager == null) {
            callback.done(null, "This phone has no password manager connection. Paste the key instead.");
            return;
        }
        Bundle option = new Bundle();
        option.putStringArrayList(KEY_ALLOWED_USER_IDS, new ArrayList<>()); // empty = any saved entry
        option.putBoolean(KEY_AUTO_SELECT, false);
        option.putInt(KEY_TYPE_PRIORITY, PRIORITY_PASSWORD);
        Bundle metadata = new Bundle();
        metadata.putBoolean(KEY_IDENTITY_DOC_UI, false);
        metadata.putBoolean(KEY_IMMEDIATE, false);
        GetCredentialRequest request = new GetCredentialRequest.Builder(metadata)
                .addCredentialOption(new CredentialOption.Builder(TYPE_PASSWORD, option, new Bundle(option)).build())
                .build();
        manager.getCredential(activity, request, null, activity.getMainExecutor(),
                new OutcomeReceiver<GetCredentialResponse, GetCredentialException>() {
                    @Override
                    public void onResult(GetCredentialResponse response) {
                        Credential credential = response.getCredential();
                        String key = credential.getData().getString(KEY_PASSWORD);
                        callback.done(key, key == null ? "The password manager sent no key. Paste it instead." : null);
                    }

                    @Override
                    public void onError(GetCredentialException e) {
                        callback.done(null, GetCredentialException.TYPE_USER_CANCELED.equals(e.getType())
                                ? null : "No saved key found. Paste it instead.");
                    }
                });
    }
}
