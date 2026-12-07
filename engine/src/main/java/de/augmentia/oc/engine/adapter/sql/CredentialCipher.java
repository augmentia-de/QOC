package de.augmentia.oc.engine.adapter.sql;

import de.augmentia.oc.engine.core.error.StoreFailure;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Optional application-level encryption for credential secrets.
 *
 * <p>The master key is read from {@code engine.credentials.key} or
 * {@code ENGINE_CREDENTIAL_KEY}. Without a key the store remains backwards
 * compatible and writes plaintext; operators should always configure a key in
 * production. Ciphertext is prefixed with {@code enc:v1:} so existing plaintext
 * rows can be read and migrated lazily.</p>
 */
final class CredentialCipher {

    private static final String PREFIX = "enc:v1:";
    private static final SecureRandom RANDOM = new SecureRandom();

    private CredentialCipher() {}

    static String encrypt(String plaintext) {
        if (plaintext == null) return null;
        byte[] key = key();
        if (key == null) return plaintext;
        try {
            byte[] iv = new byte[12];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            byte[] encrypted = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
            return PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            throw new StoreFailure("cannot encrypt credential secret", e);
        }
    }

    static String decrypt(String stored) {
        if (stored == null || !stored.startsWith(PREFIX)) return stored;
        byte[] key = key();
        if (key == null) {
            throw new StoreFailure("credential is encrypted but no master key is configured");
        }
        try {
            byte[] combined = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
            byte[] iv = new byte[12];
            byte[] encrypted = new byte[combined.length - iv.length];
            System.arraycopy(combined, 0, iv, 0, iv.length);
            System.arraycopy(combined, iv.length, encrypted, 0, encrypted.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new StoreFailure("cannot decrypt credential secret", e);
        }
    }

    private static byte[] key() {
        String configured = System.getProperty("engine.credentials.key");
        if (configured == null || configured.isBlank()) {
            configured = System.getenv("ENGINE_CREDENTIAL_KEY");
        }
        if (configured == null || configured.isBlank()) return null;
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(configured.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new StoreFailure("cannot derive credential key", e);
        }
    }
}
