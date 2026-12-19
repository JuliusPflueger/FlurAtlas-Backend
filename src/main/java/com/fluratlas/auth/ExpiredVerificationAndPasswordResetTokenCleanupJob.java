package com.fluratlas.auth;

import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Component
@RequiredArgsConstructor
public class ExpiredVerificationAndPasswordResetTokenCleanupJob {

    private final RefreshTokenRepository refreshTokens;
    private final EmailVerificationTokenRepository emailVerificationTokenRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;

    @Transactional
    @Scheduled(cron = "0 15 3 * * *", zone = "Europe/Berlin")
    public void deleteExpiredTokens() {
        Instant now = Instant.now();
        refreshTokens.deleteByExpiresAtBefore(now);
        emailVerificationTokenRepository.deleteExpired(now);
        passwordResetTokenRepository.deleteExpired(now);
    }
}
