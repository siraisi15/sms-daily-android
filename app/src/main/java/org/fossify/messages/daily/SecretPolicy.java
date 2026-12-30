package org.fossify.messages.daily;

/** Pure validation shared by the settings UI and the keystore-backed vault. */
final class SecretPolicy {
    private SecretPolicy() {}

    static boolean acceptableKey(String key) {
        if (key == null) return false;
        int length = key.length();
        if (length < 8 || length > 512) return false;
        for (int i = 0; i < length; i++) {
            char c = key.charAt(i);
            if (c < 0x21 || c > 0x7e) return false;
        }
        return true;
    }
}
