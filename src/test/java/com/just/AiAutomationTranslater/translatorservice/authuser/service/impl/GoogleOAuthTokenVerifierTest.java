package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.VerifiedOAuthIdentity;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GoogleOAuthTokenVerifierTest {

    private static final String GOOGLE_ISSUER = "https://accounts.google.com";
    private static final String NONCE = "server-issued-one-time-nonce";
    private static final String SUBJECT = "provider-subject-123";
    private static final String EMAIL = "verified@example.com";

    private RSAKey signingKey;
    private GoogleOAuthTokenVerifier verifier;

    @BeforeEach
    void setUp() throws JOSEException {
        signingKey = new RSAKeyGenerator(2048).keyID("test-key").generate();
        JwtDecoder googleDecoder = decoder(signingKey);
        verifier = new GoogleOAuthTokenVerifier(Map.of(
                "google", new GoogleOAuthTokenVerifier.ProviderConfig(
                        GOOGLE_ISSUER, Set.of(GOOGLE_ISSUER, "accounts.google.com"),
                        Set.of("google-client", "second-google-client", "android-client"), googleDecoder)));
    }

    @Test
    void verifyAcceptsValidGoogleIdentityAndReturnsProfileClaims() throws JOSEException {
        VerifiedOAuthIdentity identity = verifier.verify(" GOOGLE ",
                token(signingKey, GOOGLE_ISSUER, "google-client", Instant.now().plusSeconds(300), true), NONCE);

        assertThat(identity.provider()).isEqualTo("google");
        assertThat(identity.issuer()).isEqualTo(GOOGLE_ISSUER);
        assertThat(identity.subject()).isEqualTo(SUBJECT);
        assertThat(identity.email()).isEqualTo(EMAIL);
        assertThat(identity.name()).isEqualTo("Verified Person");
    }

    @Test
    void verifyRejectsSignatureFromUntrustedKey() throws JOSEException {
        RSAKey otherKey = new RSAKeyGenerator(2048).keyID("other-key").generate();
        assertRejected("google",
                token(otherKey, GOOGLE_ISSUER, "google-client", Instant.now().plusSeconds(300), true), NONCE);
    }

    @Test
    void verifyRejectsWrongIssuerAudienceExpiryNonceAndUnverifiedEmail() throws JOSEException {
        assertRejected("google", token(signingKey, "https://wrong.example", "google-client",
                Instant.now().plusSeconds(300), true), NONCE);
        assertRejected("google", token(signingKey, GOOGLE_ISSUER, "other-client",
                Instant.now().plusSeconds(300), true), NONCE);
        assertRejected("google", token(signingKey, GOOGLE_ISSUER, "google-client",
                Instant.now().minusSeconds(1), true), NONCE);
        assertRejected("google", token(signingKey, GOOGLE_ISSUER, "google-client",
                Instant.now().plusSeconds(300), true), "wrong-nonce");
        assertRejected("google", token(signingKey, GOOGLE_ISSUER, "google-client",
                Instant.now().plusSeconds(300), false), NONCE);
    }

    @Test
    void verifyRejectsUnknownProvidersAndMissingNonce() throws JOSEException {
        String idToken = token(signingKey, GOOGLE_ISSUER, "google-client", Instant.now().plusSeconds(300), true);
        assertRejected("facebook", idToken, NONCE);
        assertRejected("apple", idToken, NONCE);
        assertRejected("google", idToken, null);
    }

    @Test
    void verifyAllowsSeparateConfiguredAuthorizedPartyAndAudienceForAndroidClient() throws JOSEException {
        String validMultiAudienceToken = token(signingKey, GOOGLE_ISSUER,
                List.of("google-client", "second-google-client"), "google-client",
                Instant.now().plusSeconds(300), true);
        assertThatCode(() -> verifier.verify("google", validMultiAudienceToken, NONCE))
                .doesNotThrowAnyException();
        String validAndroidToken = token(signingKey, GOOGLE_ISSUER,
                List.of("google-client"), "android-client", Instant.now().plusSeconds(300), true);
        assertThatCode(() -> verifier.verify("google", validAndroidToken, NONCE))
                .doesNotThrowAnyException();

        assertRejected("google", token(signingKey, GOOGLE_ISSUER,
                List.of("google-client", "second-google-client"), "unknown-client",
                Instant.now().plusSeconds(300), true), NONCE);
        assertRejected("google", token(signingKey, GOOGLE_ISSUER,
                List.of("google-client", "second-google-client"), null,
                Instant.now().plusSeconds(300), true), NONCE);
    }

    private void assertRejected(String provider, String idToken, String nonce) {
        assertThatThrownBy(() -> verifier.verify(provider, idToken, nonce))
                .isInstanceOf(UnauthorizedAccessException.class)
                .hasMessage("Invalid social identity token");
    }

    private static JwtDecoder decoder(RSAKey key) throws JOSEException {
        return NimbusJwtDecoder.withPublicKey(key.toRSAPublicKey())
                .signatureAlgorithm(SignatureAlgorithm.RS256)
                .build();
    }

    private static String token(RSAKey key, String issuer, String audience, Instant expiresAt,
                                boolean emailVerified) throws JOSEException {
        return token(key, issuer, List.of(audience), null, expiresAt, emailVerified);
    }

    private static String token(RSAKey key, String issuer, List<String> audiences, String authorizedParty,
                                Instant expiresAt, boolean emailVerified) throws JOSEException {
        JWTClaimsSet.Builder claimsBuilder = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .subject(SUBJECT)
                .audience(audiences)
                .issueTime(Date.from(Instant.now().minusSeconds(5)))
                .expirationTime(Date.from(expiresAt))
                .claim("nonce", NONCE)
                .claim("email", EMAIL)
                .claim("email_verified", emailVerified)
                .claim("name", "Verified Person");
        if (authorizedParty != null) claimsBuilder.claim("azp", authorizedParty);
        JWTClaimsSet claims = claimsBuilder.build();
        SignedJWT signedJWT = new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(), claims);
        signedJWT.sign(new RSASSASigner(key.toPrivateKey()));
        return signedJWT.serialize();
    }
}