package com.fluratlas.auth;

import com.fluratlas.user.AppUserEntity;
import com.fluratlas.user.AppUserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;

@Service
@RequiredArgsConstructor
public class PasswordResetService {

    private static final int TOKEN_BYTES = 32;

    private final PasswordResetTokenRepository tokenRepository;
    private final AppUserRepository appUserRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final SecureRandom secureRandom = new SecureRandom();

    @Value("${app.password-reset.expiration-minutes:30}")
    private long expirationMinutes;

    @Value("${app.password-reset.request-cooldown-seconds:60}")
    private long requestCooldownSeconds;

    public void issuePasswordResetEmail(AppUserEntity user) {
        Instant now = Instant.now();
        if (tokenRepository.findFirstByUser_IdAndUsedAtIsNullOrderByCreatedAtDesc(user.getId())
                .filter(token -> token.getCreatedAt().isAfter(now.minusSeconds(requestCooldownSeconds)))
                .isPresent()) {
            return;
        }

        tokenRepository.findByUser_IdAndUsedAtIsNull(user.getId())
                .forEach(token -> token.setUsedAt(now));

        String rawToken = generateToken();
        PasswordResetTokenEntity token = new PasswordResetTokenEntity();
        token.setUser(user);
        token.setTokenHash(hashToken(rawToken));
        token.setExpiresAt(now.plus(expirationMinutes, ChronoUnit.MINUTES));
        tokenRepository.save(token);

        eventPublisher.publishEvent(new PasswordResetEmailRequested(
                user.getEmail(),
                user.getUsername(),
                rawToken
        ));
    }

    public AppUserEntity consumeToken(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw invalidToken();
        }

        String tokenHash = hashToken(rawToken);
        Long userId = tokenRepository.findUserIdByTokenHash(tokenHash)
                .orElseThrow(this::invalidToken);
        AppUserEntity user = appUserRepository.findByIdForUpdate(userId)
                .orElseThrow(this::invalidToken);
        PasswordResetTokenEntity token = tokenRepository.findByTokenHashForUpdate(tokenHash)
                .orElseThrow(this::invalidToken);
        Instant now = Instant.now();
        if (token.getUsedAt() != null || !token.getExpiresAt().isAfter(now)) {
            throw invalidToken();
        }

        invalidateActiveTokens(user);
        return user;
    }

    public void invalidateActiveTokens(AppUserEntity user) {
        Instant now = Instant.now();
        tokenRepository.findByUser_IdAndUsedAtIsNull(user.getId())
                .forEach(token -> token.setUsedAt(now));
    }

    private String generateToken() {
        byte[] randomBytes = new byte[TOKEN_BYTES];
        secureRandom.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }

    private String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }

    private ResponseStatusException invalidToken() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password reset token is invalid or expired");
    }
}
