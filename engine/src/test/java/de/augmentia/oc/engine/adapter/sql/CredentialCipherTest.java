package de.augmentia.oc.engine.adapter.sql;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CredentialCipherTest {

    @AfterEach
    void clearKey() {
        System.clearProperty("engine.credentials.key");
    }

    @Test
    void encryptsAndDecryptsWithConfiguredKey() {
        System.setProperty("engine.credentials.key", "test-master-key");
        String plaintext = "sk-super-secret";
        String encrypted = CredentialCipher.encrypt(plaintext);
        assertThat(encrypted).startsWith("enc:v1:").doesNotContain(plaintext);
        assertThat(CredentialCipher.decrypt(encrypted)).isEqualTo(plaintext);
    }

    @Test
    void leavesLegacyPlaintextUntouchedWithoutKey() {
        String plaintext = "legacy-secret";
        assertThat(CredentialCipher.encrypt(plaintext)).isEqualTo(plaintext);
        assertThat(CredentialCipher.decrypt(plaintext)).isEqualTo(plaintext);
    }
}
