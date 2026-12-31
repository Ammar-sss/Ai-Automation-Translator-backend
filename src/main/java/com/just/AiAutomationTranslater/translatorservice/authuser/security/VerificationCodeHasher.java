package com.just.AiAutomationTranslater.translatorservice.authuser.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HexFormat;

@Component
public class VerificationCodeHasher {

    private static final String ALGORITHM = "HmacSHA256";
    private final SecretKeySpec key;

    public VerificationCodeHasher(@Value("${app.verification.hmac-secret}") String base64Secret) {
        byte[] secret = Base64.getDecoder().decode(base64Secret);
        if (secret.length < 32) {
            throw new IllegalArgumentException("Verification HMAC secret must decode to at least 32 bytes");
        }
        this.key = new SecretKeySpec(secret, ALGORITHM);
    }

    public String hash(long userId, String code) {
        return hashValue(userId + ":" + code);
    }

    public String hashPendingRegistration(long pendingRegistrationId, String code) {
        return hashValue("pending-registration:" + pendingRegistrationId + ":" + code);
    }

    private String hashValue(String value) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            byte[] digest = mac.doFinal(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException("Unable to hash verification code", e);
        }
    }
}
