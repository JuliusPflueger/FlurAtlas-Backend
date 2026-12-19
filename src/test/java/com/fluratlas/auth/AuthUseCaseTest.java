package com.fluratlas.auth;

import com.fluratlas.auth.dto.LoginRequest;
import com.fluratlas.auth.dto.RegisterRequest;
import com.fluratlas.user.AppUserEntity;
import com.fluratlas.user.AppUserRepository;
import com.fluratlas.user.CurrentUserService;
import com.fluratlas.user.Role;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.server.ResponseStatusException;

import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuthUseCaseTest {
    private final AppUserRepository users = mock(AppUserRepository.class);
    private final RefreshTokenRepository refreshTokens = mock(RefreshTokenRepository.class);
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder(4);
    private final JwtService jwt = new JwtService("isolated-test-key-with-more-than-thirty-two-characters", 10, 30);
    private final EmailVerificationService verification = mock(EmailVerificationService.class);
    private final AuthUseCase auth = new AuthUseCase(users, refreshTokens, passwords, jwt, verification,
            mock(PasswordResetService.class), mock(CurrentUserService.class));

    @Test
    void registersWithBcryptAndRequiresVerifiedEmail() {
        when(users.saveAndFlush(any())).thenAnswer(invocation -> {
            AppUserEntity user = invocation.getArgument(0);
            user.setId(5L);
            return user;
        });
        String password = "A private test phrase";
        auth.register(new RegisterRequest("atlas-user", "Atlas@EXAMPLE.test", password));
        var captured = ArgumentCaptor.forClass(AppUserEntity.class);
        verify(verification).issueVerificationEmail(captured.capture(), eq(false));
        var user = captured.getValue();
        assertThat(user.getEmail()).isEqualTo("atlas@example.test");
        assertThat(user.isEmailVerified()).isFalse();
        assertThat(passwords.matches(password, user.getPasswordHash())).isTrue();
        when(users.findByEmailForUpdate(user.getEmail())).thenReturn(Optional.of(user));
        assertThatThrownBy(() -> auth.login(new LoginRequest("ATLAS@example.test", password)))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("403");
        verifyNoInteractions(refreshTokens);
    }

    @Test
    void createsJwtAndPersistsOnlyRefreshTokenHash() {
        var user = AppUserEntity.builder().id(5L).username("atlas-user").email("atlas@example.test")
                .emailVerified(true).passwordHash(passwords.encode("A private test phrase")).role(Role.USER).build();
        when(users.findByUsernameForUpdate("atlas-user")).thenReturn(Optional.of(user));
        assertThatThrownBy(() -> auth.login(new LoginRequest("atlas-user", "Wrong password")))
                .isInstanceOf(ResponseStatusException.class).hasMessageContaining("401");
        var response = auth.login(new LoginRequest("atlas-user", "A private test phrase"));
        var claims = jwt.parseClaims(response.accessToken());
        var token = ArgumentCaptor.forClass(RefreshTokenEntity.class);
        verify(refreshTokens).save(token.capture());
        assertThat(claims.getSubject()).isEqualTo("5");
        assertThat(claims.get("sid")).isEqualTo(token.getValue().getSessionId().toString());
        assertThat(token.getValue().getTokenHash()).hasSize(64).isNotEqualTo(response.refreshToken());
    }
}
