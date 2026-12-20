package com.fluratlas.auth;

import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Limits abuse-prone authentication and credential-verification actions. Limits
 * are deliberately kept in-process because this application currently runs as one backend instance.
 */
@Component
public class AuthRateLimiter {

    private static final int FAILED_CREDENTIAL_CAPACITY = 5;
    private static final Duration FAILED_CREDENTIAL_REFILL_INTERVAL = Duration.ofMinutes(1);
    private static final Duration REGISTRATION_WINDOW = Duration.ofMinutes(30);
    private static final Duration PASSWORD_WINDOW = Duration.ofHours(1);
    private static final Duration RESET_WINDOW = Duration.ofMinutes(15);

    private final ConcurrentHashMap<String, FailedAttemptTokenBucket> failedCredentialBuckets = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, FixedWindow> windows = new ConcurrentHashMap<>();
    private final AtomicLong lastCleanupAtMillis = new AtomicLong();

    public void checkParcelReview(Long userId) {
        check("parcel-review:" + userId, 20, Duration.ofMinutes(1));
    }

    public void checkLoginAddress(String address) {
        check("login:ip:" + normalize(address), 30, Duration.ofMinutes(5));
    }

    public void checkLogin(String username) {
        checkFailedCredentialAttempts("login:" + normalize(username));
    }

    public void recordFailedLogin(String username) {
        recordFailedCredentialAttempt("login:" + normalize(username));
    }

    public void checkPasswordChange(Long userId) {
        checkFailedCredentialAttempts("password-change:" + userId);
    }

    public void recordFailedPasswordChange(Long userId) {
        recordFailedCredentialAttempt("password-change:" + userId);
    }

    public void checkRegistration(String clientAddress, String username, String email) {
        check("registration:ip:" + normalize(clientAddress), 10, REGISTRATION_WINDOW);
        check("registration:username:" + normalize(username), 5, REGISTRATION_WINDOW);
        check("registration:email:" + normalize(email), 5, REGISTRATION_WINDOW);
    }

    public void checkPasswordResetRequest(String clientAddress, String email) {
        check("password-reset-request:ip:" + normalize(clientAddress), 5, PASSWORD_WINDOW);
        check("password-reset-request:email:" + normalize(email), 3, PASSWORD_WINDOW);
    }

    public void checkPasswordReset(String clientAddress) {
        check("password-reset:ip:" + normalize(clientAddress), 10, RESET_WINDOW);
    }

    private void checkFailedCredentialAttempts(String key) {
        long now = System.currentTimeMillis();
        removeExpiredWindows(now);
        FailedAttemptTokenBucket bucket = failedCredentialBuckets.get(key);
        if (bucket == null) {
            return;
        }

        long retryAfterSeconds = bucket.retryAfterSeconds(now);
        if (retryAfterSeconds > 0) {
            throw new AuthRateLimitExceededException(retryAfterSeconds);
        }
    }

    private void recordFailedCredentialAttempt(String key) {
        long now = System.currentTimeMillis();
        removeExpiredWindows(now);
        failedCredentialBuckets
                .computeIfAbsent(key, ignored -> new FailedAttemptTokenBucket(now))
                .consume(now);
    }

    private void check(String key, int limit, Duration window) {
        long now = System.currentTimeMillis();
        removeExpiredWindows(now);
        AtomicLong retryAfterMillis = new AtomicLong();

        windows.compute(key, (ignored, current) -> {
            if (current == null || current.expiresAtMillis() <= now) {
                return new FixedWindow(now + window.toMillis(), 1);
            }
            if (current.requestCount() >= limit) {
                retryAfterMillis.set(Math.max(1, current.expiresAtMillis() - now));
                return current;
            }
            return new FixedWindow(current.expiresAtMillis(), current.requestCount() + 1);
        });

        if (retryAfterMillis.get() > 0) {
            throw new AuthRateLimitExceededException(Math.max(1, (retryAfterMillis.get() + 999) / 1000));
        }
    }

    private void removeExpiredWindows(long now) {
        long lastCleanup = lastCleanupAtMillis.get();
        if (now - lastCleanup < Duration.ofMinutes(1).toMillis()
                || !lastCleanupAtMillis.compareAndSet(lastCleanup, now)) {
            return;
        }
        windows.entrySet().removeIf(entry -> entry.getValue().expiresAtMillis() <= now);
        failedCredentialBuckets.entrySet().removeIf(entry -> entry.getValue().isFull(now));
    }

    private String normalize(String value) {
        if (value == null || value.isBlank()) {
            return "unknown";
        }
        return value.trim().toLowerCase(Locale.ROOT);
    }

    private record FixedWindow(long expiresAtMillis, int requestCount) {
    }

    private static final class FailedAttemptTokenBucket {

        private double availableTokens = FAILED_CREDENTIAL_CAPACITY;
        private long lastRefillAtMillis;

        private FailedAttemptTokenBucket(long now) {
            this.lastRefillAtMillis = now;
        }

        private synchronized long retryAfterSeconds(long now) {
            refill(now);
            if (availableTokens >= 1) {
                return 0;
            }
            long remainingMillis = (long) Math.ceil(
                    (1 - availableTokens) * FAILED_CREDENTIAL_REFILL_INTERVAL.toMillis()
            );
            return Math.max(1, (remainingMillis + 999) / 1000);
        }

        private synchronized void consume(long now) {
            refill(now);
            availableTokens = Math.max(0, availableTokens - 1);
        }

        private synchronized boolean isFull(long now) {
            refill(now);
            return availableTokens >= FAILED_CREDENTIAL_CAPACITY;
        }

        private void refill(long now) {
            long elapsedMillis = now - lastRefillAtMillis;
            if (elapsedMillis <= 0) {
                return;
            }
            availableTokens = Math.min(
                    FAILED_CREDENTIAL_CAPACITY,
                    availableTokens + (double) elapsedMillis / FAILED_CREDENTIAL_REFILL_INTERVAL.toMillis()
            );
            lastRefillAtMillis = now;
        }
    }
}
