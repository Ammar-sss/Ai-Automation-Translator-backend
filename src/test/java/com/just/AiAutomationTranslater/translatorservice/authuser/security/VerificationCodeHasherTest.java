package com.just.AiAutomationTranslater.translatorservice.authuser.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class VerificationCodeHasherTest {

    private static final String SECRET = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    @Test
    void hash_isDeterministicAndBoundToUserAndCode() {
        VerificationCodeHasher hasher = new VerificationCodeHasher(SECRET);

        String hash = hasher.hash(7L, "123456");

        assertThat(hash).matches("[a-f0-9]{64}");
        assertThat(hasher.hash(7L, "123456")).isEqualTo(hash);
        assertThat(hasher.hash(8L, "123456")).isNotEqualTo(hash);
        assertThat(hasher.hash(7L, "654321")).isNotEqualTo(hash);
    }

    @Test
    void constructor_rejectsSecretsShorterThan32Bytes() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new VerificationCodeHasher("AQID"));
    }
}
