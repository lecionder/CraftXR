package dev.craftxr.core.security;

import java.io.IOException;

/**
 * Encrypts small secrets (refresh tokens) before they touch disk. The Android implementation
 * uses an AES-GCM key held in the Android Keystore; tests use a fake.
 */
public interface SecretCipher {
    byte[] encrypt(byte[] plaintext) throws IOException;

    /** @throws IOException if the data was tampered with or the key is gone (e.g. app data restored elsewhere). */
    byte[] decrypt(byte[] ciphertext) throws IOException;
}
