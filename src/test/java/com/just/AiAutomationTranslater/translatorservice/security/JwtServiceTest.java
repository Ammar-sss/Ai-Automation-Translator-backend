package com.just.AiAutomationTranslater.translatorservice.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.Test;

import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=";

    private final JwtService jwtService = new JwtService(SECRET, 15, 60);

    @Test
    void accessToken_containsSubjectIssuerAndConfiguredExpiration() {
        String token = jwtService.generateAccessToken("alice@example.com");

        Claims claims = jwtService.parseAccessClaims(token);

        assertThat(claims.getSubject()).isEqualTo("alice@example.com");
        assertThat(claims.getIssuer()).isEqualTo("translator-service");
        assertThat(claims.getExpiration()).isAfter(new Date());
        assertThat(jwtService.getUsernameFromAccessToken(token)).isEqualTo("alice@example.com");
        assertThat(jwtService.getAccessTokenExpirationSeconds()).isEqualTo(15 * 60);
    }

    @Test
    void refreshToken_hasSeparateIssuerAndUniqueTokenId() {
        String firstToken = jwtService.generateRefreshToken("alice@example.com");
        String secondToken = jwtService.generateRefreshToken("alice@example.com");
        Claims firstClaims = jwtService.parseRefreshClaims(firstToken);
        Claims secondClaims = jwtService.parseRefreshClaims(secondToken);

        assertThat(firstClaims.getIssuer()).isEqualTo("translator-service-refresh");
        assertThat(firstClaims.getSubject()).isEqualTo("alice@example.com");
        assertThat(firstClaims.getId()).isNotBlank().isNotEqualTo(secondClaims.getId());
        assertThat(firstClaims.getExpiration()).isAfter(new Date());
        assertThat(jwtService.getUsernameFromRefreshToken(firstToken)).isEqualTo("alice@example.com");
        assertThat(jwtService.getRefreshTokenExpirationSeconds()).isEqualTo(60 * 60);
    }

    @Test
    void parsersRejectTokensIssuedForTheOtherTokenType() {
        String accessToken = jwtService.generateAccessToken("alice@example.com");
        String refreshToken = jwtService.generateRefreshToken("alice@example.com");

        assertThatThrownBy(() -> jwtService.parseAccessClaims(refreshToken))
                .isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> jwtService.parseRefreshClaims(accessToken))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void parserRejectsExpiredAndInvalidlySignedTokens() {
        long now = System.currentTimeMillis();
        String expiredToken = Jwts.builder()
                .subject("alice@example.com")
                .issuer("translator-service")
                .issuedAt(new Date(now - 120_000))
                .expiration(new Date(now - 60_000))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(SECRET)))
                .compact();
        String tokenWithWrongSignature = Jwts.builder()
                .subject("alice@example.com")
                .issuer("translator-service")
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(
                        "AQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQEBAQE=")))
                .compact();

        assertThatThrownBy(() -> jwtService.parseAccessClaims(expiredToken))
                .isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> jwtService.parseAccessClaims(tokenWithWrongSignature))
                .isInstanceOf(JwtException.class);
    }
}