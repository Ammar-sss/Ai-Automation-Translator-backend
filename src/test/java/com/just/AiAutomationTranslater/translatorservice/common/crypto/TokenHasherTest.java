package com.just.AiAutomationTranslater.translatorservice.common.crypto;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TokenHasherTest {

    @Test
    void sha256_returnsDeterministicLowercaseHexDigest() {
        String hash = TokenHasher.sha256("abc");

        assertThat(hash).isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
        assertThat(TokenHasher.sha256("abc")).isEqualTo(hash);
        assertThat(TokenHasher.sha256("different-token")).isNotEqualTo(hash);
    }
}