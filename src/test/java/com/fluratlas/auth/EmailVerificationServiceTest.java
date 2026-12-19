package com.fluratlas.auth;

import com.fluratlas.user.AppUserEntity;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmailVerificationServiceTest {

    private RepositoryStub repositoryStub;
    private List<Object> publishedEvents;
    private EmailVerificationService service;

    @BeforeEach
    void setUp() {
        repositoryStub = new RepositoryStub();
        EmailVerificationTokenRepository repository = (EmailVerificationTokenRepository) Proxy.newProxyInstance(
                EmailVerificationTokenRepository.class.getClassLoader(),
                new Class<?>[]{EmailVerificationTokenRepository.class},
                (proxy, method, arguments) -> repositoryStub.invoke(method.getName(), arguments)
        );
        publishedEvents = new ArrayList<>();
        ApplicationEventPublisher eventPublisher = publishedEvents::add;
        service = new EmailVerificationService(repository, eventPublisher);
        ReflectionTestUtils.setField(service, "expirationHours", 24L);
        ReflectionTestUtils.setField(service, "resendCooldownSeconds", 60L);
    }

    @Test
    void storesOnlyTokenHashAndPublishesRawToken() {
        AppUserEntity user = user();

        service.issueVerificationEmail(user, false);

        VerificationEmailRequested event = (VerificationEmailRequested) publishedEvents.getFirst();
        assertThat(repositoryStub.savedToken.getTokenHash()).hasSize(64).isNotEqualTo(event.token());
        assertThat(repositoryStub.savedToken.getExpiresAt()).isAfter(Instant.now().plusSeconds(23 * 60 * 60));
        assertThat(event.email()).isEqualTo(user.getEmail());
    }

    @Test
    void verifiesUserAndConsumesAllActiveTokens() {
        AppUserEntity user = user();
        EmailVerificationTokenEntity requestedToken = token(user, Instant.now().plusSeconds(60));
        EmailVerificationTokenEntity otherToken = token(user, Instant.now().plusSeconds(60));
        repositoryStub.foundToken = requestedToken;
        repositoryStub.activeTokens = List.of(requestedToken, otherToken);

        service.verify("raw-token");

        assertThat(user.isEmailVerified()).isTrue();
        assertThat(requestedToken.getUsedAt()).isNotNull();
        assertThat(otherToken.getUsedAt()).isNotNull();
    }

    @Test
    void rejectsExpiredToken() {
        AppUserEntity user = user();
        repositoryStub.foundToken = token(user, Instant.now().minusSeconds(1));

        assertThatThrownBy(() -> service.verify("raw-token"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("invalid or expired");
        assertThat(user.isEmailVerified()).isFalse();
    }

    private AppUserEntity user() {
        AppUserEntity user = new AppUserEntity();
        user.setId(42L);
        user.setUsername("paul");
        user.setEmail("paul@example.com");
        return user;
    }

    private EmailVerificationTokenEntity token(AppUserEntity user, Instant expiresAt) {
        EmailVerificationTokenEntity token = new EmailVerificationTokenEntity();
        token.setUser(user);
        token.setExpiresAt(expiresAt);
        return token;
    }

    private static class RepositoryStub {
        private EmailVerificationTokenEntity savedToken;
        private EmailVerificationTokenEntity foundToken;
        private List<EmailVerificationTokenEntity> activeTokens = List.of();

        Object invoke(String methodName, Object[] arguments) {
            return switch (methodName) {
                case "save" -> {
                    savedToken = (EmailVerificationTokenEntity) arguments[0];
                    yield savedToken;
                }
                case "findByTokenHash" -> Optional.ofNullable(foundToken);
                case "findByUser_IdAndUsedAtIsNull" -> activeTokens;
                case "findFirstByUser_IdAndUsedAtIsNullOrderByCreatedAtDesc" -> Optional.empty();
                default -> throw new UnsupportedOperationException("Unexpected repository method: " + methodName);
            };
        }
    }
}
