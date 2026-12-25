package com.just.AiAutomationTranslater.translatorservice.notification.email.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmailCodeCipherTest {

    private final EmailCodeCipher cipher = new EmailCodeCipher("a sufficiently long test encryption key");

    @Test
    void encryptAndDecrypt_roundTripsWithoutPersistingPlaintext() {
        String code = "482913";

        String encryptedCode = cipher.encrypt(code);

        assertThat(encryptedCode).doesNotContain(code);
        assertThat(cipher.decrypt(encryptedCode)).isEqualTo(code);
    }

    @Test
    void decrypt_rejectsModifiedCiphertext() {
        String encryptedCode = cipher.encrypt("482913");
        char firstCharacter = encryptedCode.charAt(0);
        String modifiedCode = (firstCharacter == 'A' ? "B" : "A") + encryptedCode.substring(1);

        assertThatThrownBy(() -> cipher.decrypt(modifiedCode))
                .isInstanceOf(IllegalStateException.class);
    }
}