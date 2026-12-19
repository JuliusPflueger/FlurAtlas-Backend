package com.fluratlas.auth;

import com.fluratlas.user.AppUserEntity;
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
public class EmailVerificationService {

    private static final int TOKEN_BYTES = 32;

    private final EmailVerificationTokenRepository tokenRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final SecureRandom secureRandom = new SecureRandom();

    @Value("${app.email-verification.expiration-hours:24}")
    private long expirationHours;

    @Value("${app.email-verification.resend-cooldown-seconds:60}")
    private long resendCooldownSeconds;

    public void issueVerificationEmail(AppUserEntity user, boolean respectCooldown) {
        Instant now = Instant.now();
        if (respectCooldown && tokenRepository
                .findFirstByUser_IdAndUsedAtIsNullOrderByCreatedAtDesc(user.getId())
                .filter(token -> token.getCreatedAt().isAfter(now.minusSeconds(resendCooldownSeconds)))
                .isPresent()) {
            return;
        }

        tokenRepository.findByUser_IdAndUsedAtIsNull(user.getId())
                .forEach(token -> token.setUsedAt(now));

        String rawToken = generateToken();
        EmailVerificationTokenEntity token = new EmailVerificationTokenEntity();
        token.setUser(user);
        token.setTokenHash(hashToken(rawToken));
        token.setExpiresAt(now.plus(expirationHours, ChronoUnit.HOURS));
        tokenRepository.save(token);

        eventPublisher.publishEvent(new VerificationEmailRequested(
                user.getEmail(),
                user.getUsername(),
                rawToken
        ));
    }

    public void verify(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) {
            throw invalidToken();
        }

        EmailVerificationTokenEntity token = tokenRepository.findByTokenHash(hashToken(rawToken))
                .orElseThrow(this::invalidToken);
        AppUserEntity user = token.getUser();

        if (user.isEmailVerified()) {
            return;
        }

        Instant now = Instant.now();
        if (token.getUsedAt() != null || !token.getExpiresAt().isAfter(now)) {
            throw invalidToken();
        }

        user.setEmailVerified(true);
        tokenRepository.findByUser_IdAndUsedAtIsNull(user.getId())
                .forEach(activeToken -> activeToken.setUsedAt(now));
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
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, "Verification token is invalid or expired");
    }
}
