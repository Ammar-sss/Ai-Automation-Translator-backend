package com.just.AiAutomationTranslater.translatorservice.authuser.service.impl;

import com.just.AiAutomationTranslater.translatorservice.authuser.dto.VerifiedOAuthIdentity;
import com.just.AiAutomationTranslater.translatorservice.authuser.service.OAuthTokenVerifier;
import com.just.AiAutomationTranslater.translatorservice.exceptions.UnauthorizedAccessException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

@Service
public class GoogleOAuthTokenVerifier implements OAuthTokenVerifier {
    private static final String GOOGLE = "google";
    private static final String GOOGLE_ISSUER = "https://accounts.google.com";
    private final Map<String, ProviderConfig> providers;

    @Autowired
    public GoogleOAuthTokenVerifier(
            @Value("${app.auth.social.google.jwk-set-uri}") String googleJwkSetUri,
            @Value("${app.auth.social.google.client-ids:}") String googleClientIds) {
        this(Map.of(
                GOOGLE, new ProviderConfig(GOOGLE_ISSUER, Set.of(GOOGLE_ISSUER, "accounts.google.com"),
                        parseClientIds(googleClientIds), createDecoder(googleJwkSetUri))));
    }

    GoogleOAuthTokenVerifier(Map<String, ProviderConfig> providers) {
        this.providers = Map.copyOf(providers);
    }

    @Override
    public VerifiedOAuthIdentity verify(String provider, String idToken, String expectedNonce) {
        String normalizedProvider = provider == null ? "" : provider.trim().toLowerCase(Locale.ROOT);
        ProviderConfig config = providers.get(normalizedProvider);
        if (config == null || config.clientIds().isEmpty() || isBlank(idToken) || isBlank(expectedNonce)) {
            throw invalidToken();
        }

        Jwt jwt;
        try {
            jwt = config.decoder().decode(idToken);
        } catch (JwtException exception) {
            throw invalidToken();
        }

        String issuer = jwt.getIssuer() == null ? null : jwt.getIssuer().toString();
        if (!config.acceptedIssuers().contains(issuer)
                || jwt.getExpiresAt() == null || !jwt.getExpiresAt().isAfter(Instant.now())
                || !validAudience(jwt, config.clientIds()) || !validNonce(jwt, expectedNonce)) {
            throw invalidToken();
        }

        String subject = jwt.getSubject();
        String email = jwt.getClaimAsString("email");
        Object emailVerified = jwt.getClaims().get("email_verified");
        if (isBlank(subject) || isBlank(email)
                || !(Boolean.TRUE.equals(emailVerified) || "true".equalsIgnoreCase(String.valueOf(emailVerified)))) {
            throw invalidToken();
        }
        String name = jwt.getClaimAsString("name");
        return new VerifiedOAuthIdentity(normalizedProvider, config.issuer(), subject, email.trim(),
                isBlank(name) ? null : name.trim());
    }

    private static boolean validAudience(Jwt jwt, Set<String> clientIds) {
        if (jwt.getAudience() == null || jwt.getAudience().stream().noneMatch(clientIds::contains)) return false;
        Object authorizedPartyClaim = jwt.getClaims().get("azp");
        if (authorizedPartyClaim == null) return jwt.getAudience().size() == 1;
        if (!(authorizedPartyClaim instanceof String authorizedParty) || isBlank(authorizedParty)) return false;
        return clientIds.contains(authorizedParty);
    }

    private static boolean validNonce(Jwt jwt, String expectedNonce) {
        String nonce = jwt.getClaimAsString("nonce");
        return !isBlank(nonce) && MessageDigest.isEqual(expectedNonce.getBytes(StandardCharsets.UTF_8),
                nonce.getBytes(StandardCharsets.UTF_8));
    }

    private static Set<String> parseClientIds(String value) {
        return Arrays.stream(value.split(",")).map(String::trim).filter(id -> !id.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
    }

    private static JwtDecoder createDecoder(String jwkSetUri) {
        URI uri = URI.create(jwkSetUri);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
            throw new IllegalStateException("Social identity JWK set URI must use HTTPS");
        }
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri)
                .jwsAlgorithm(SignatureAlgorithm.RS256).build();
        decoder.setJwtValidator(JwtValidators.createDefault());
        return decoder;
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static UnauthorizedAccessException invalidToken() {
        return new UnauthorizedAccessException("Invalid social identity token");
    }

    record ProviderConfig(String issuer, Set<String> acceptedIssuers, Set<String> clientIds, JwtDecoder decoder) {
        ProviderConfig {
            acceptedIssuers = Set.copyOf(acceptedIssuers);
            clientIds = Set.copyOf(clientIds);
        }
    }
}