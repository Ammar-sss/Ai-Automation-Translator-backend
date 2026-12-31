package com.just.AiAutomationTranslater.translatorservice.authuser.security;

import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HexFormat;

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
    void hash_keepsTheExistingUserVerificationFormatAndSeparatesPendingRegistrations() throws Exception {
        VerificationCodeHasher hasher = new VerificationCodeHasher(SECRET);
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(Base64.getDecoder().decode(SECRET), "HmacSHA256"));
        String oldUserHash = HexFormat.of().formatHex(mac.doFinal("7:123456".getBytes(StandardCharsets.UTF_8)));

        assertThat(hasher.hash(7L, "123456")).isEqualTo(oldUserHash);
        assertThat(hasher.hashPendingRegistration(7L, "123456")).isNotEqualTo(oldUserHash);
    }

    @Test
    void constructor_rejectsSecretsShorterThan32Bytes() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new VerificationCodeHasher("AQID"));
    }
}
