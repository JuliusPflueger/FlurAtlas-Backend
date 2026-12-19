package com.fluratlas.auth;

import com.fluratlas.user.AppUserEntity;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

@Service
public class JwtService {

    private final byte[] signingKeyBytes;
    private final Key signingKey;
    private final Duration accessTokenExpiration;
    private final Duration refreshTokenExpiration;

    public JwtService(
            @Value("${app.jwt.secret}") String jwtSecret,
            @Value("${app.jwt.access-token-expiration-minutes}") long accessTokenExpirationMinutes,
            @Value("${app.jwt.refresh-token-expiration-days}") long refreshTokenExpirationDays
    ) {
        if (jwtSecret.length() < 32) {
            throw new IllegalArgumentException("JWT_SECRET requires at least 32 characters");
        }
        this.signingKeyBytes = sha256(jwtSecret);
        this.signingKey = Keys.hmacShaKeyFor(signingKeyBytes);
        this.accessTokenExpiration = Duration.ofMinutes(accessTokenExpirationMinutes);
        this.refreshTokenExpiration = Duration.ofDays(refreshTokenExpirationDays);
    }

    public String createAccessToken(AppUserEntity user, UUID sessionId) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(accessTokenExpiration);

        return Jwts.builder()
                .subject(user.getId().toString())
                .claim("role", user.getRole().name())
                .claim("version", user.getTokenVersion())
                .claim("sid", sessionId.toString())
                .issuer("fluratlas")
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiresAt))
                .signWith(signingKey)
                .compact();
    }

    public Claims parseClaims(String token) {
        return Jwts.parser()
                .requireIssuer("fluratlas")
                .verifyWith(Keys.hmacShaKeyFor(signingKeyBytes))
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public long getAccessTokenExpirationSeconds() {
        return accessTokenExpiration.toSeconds();
    }

    public Instant getRefreshTokenExpiresAt() {
        return Instant.now().plus(refreshTokenExpiration);
    }

    private byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (Exception exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
