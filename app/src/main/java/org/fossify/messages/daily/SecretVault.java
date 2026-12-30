package org.fossify.messages.daily;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * API keys live in a separate prefs file as AES-256-GCM ciphertext. The encryption key is generated
 * in AndroidKeyStore and is never exportable. Provider + normalized HTTPS base URL are bound as AAD;
 * therefore an old ciphertext cannot silently be used after switching address, even without removal.
 */
final class SecretVault {
    private static final String FILE = "assistant_secrets";
    private static final String ALIAS = "assistant_api_key_v1";
    private static final String KEY_CIPHER = "ct";
    private static final String KEY_IV = "iv";
    private static final String KEY_BINDING = "binding";
    private static final int GCM_BITS = 128;
    private final SharedPreferences prefs;

    SecretVault(Context context) {
        prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    synchronized boolean saveKey(String providerId, String baseUrl, String key) {
        if (!SecretPolicy.acceptableKey(key)) return false;
        try {
            String binding = Endpoint.binding(providerId, baseUrl);
            SecretKey secret = getOrCreateKey();
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, secret);
            cipher.updateAAD(binding.getBytes(StandardCharsets.UTF_8));
            byte[] encrypted = cipher.doFinal(key.getBytes(StandardCharsets.UTF_8));
            return prefs.edit()
                    .putString(KEY_CIPHER, Base64.encodeToString(encrypted, Base64.NO_WRAP))
                    .putString(KEY_IV, Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                    .putString(KEY_BINDING, binding)
                    .commit();
        } catch (Exception failed) {
            return false;
        }
    }

    /** Returns the key only for the matching provider and normalized address; otherwise null. */
    synchronized String loadKey(String providerId, String baseUrl) {
        try {
            String expected = Endpoint.binding(providerId, baseUrl);
            if (!expected.equals(prefs.getString(KEY_BINDING, ""))) return null;
            String cipherText = prefs.getString(KEY_CIPHER, null);
            String ivText = prefs.getString(KEY_IV, null);
            if (cipherText == null || ivText == null) return null;
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            if (!keyStore.containsAlias(ALIAS)) return null;
            SecretKey secret = (SecretKey) keyStore.getKey(ALIAS, null);
            if (secret == null) return null;
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, secret,
                    new GCMParameterSpec(GCM_BITS, Base64.decode(ivText, Base64.NO_WRAP)));
            cipher.updateAAD(expected.getBytes(StandardCharsets.UTF_8));
            byte[] plain = cipher.doFinal(Base64.decode(cipherText, Base64.NO_WRAP));
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception failed) {
            return null;
        }
    }

    synchronized boolean hasKey(String providerId, String baseUrl) {
        return loadKey(providerId, baseUrl) != null;
    }

    synchronized void clearKey() {
        prefs.edit().clear().commit();
        try {
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            if (keyStore.containsAlias(ALIAS)) keyStore.deleteEntry(ALIAS);
        } catch (Exception ignored) {
            // The ciphertext is already gone; an orphaned keystore alias cannot decrypt anything.
        }
    }

    private static SecretKey getOrCreateKey() throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (keyStore.containsAlias(ALIAS)) {
            SecretKey existing = (SecretKey) keyStore.getKey(ALIAS, null);
            if (existing != null) return existing;
        }
        KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build());
        return generator.generateKey();
    }
}
