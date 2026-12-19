package com.fluratlas.auth;

import com.fluratlas.auth.dto.AuthResponse;
import com.fluratlas.auth.dto.ChangePasswordRequest;
import com.fluratlas.auth.dto.LoginRequest;
import com.fluratlas.auth.dto.RefreshTokenRequest;
import com.fluratlas.auth.dto.RegisterRequest;
import com.fluratlas.auth.dto.RegistrationResponse;
import com.fluratlas.user.AppUserEntity;
import com.fluratlas.user.AppUserRepository;
import com.fluratlas.user.CurrentUserService;
import com.fluratlas.user.Role;
import com.fluratlas.user.UserResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuthUseCase {

    private static final int REFRESH_TOKEN_BYTES = 64;

    private final AppUserRepository appUserRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final EmailVerificationService emailVerificationService;
    private final PasswordResetService passwordResetService;
    private final CurrentUserService currentUserService;
    private final SecureRandom secureRandom = new SecureRandom();

    @Autowired
    private InitialSetupStateRepository setupState;

    @Value("${app.auth.registration-enabled:false}")
    private boolean registrationEnabled = true;
    @Value("${app.auth.email-verification-required:false}")
    private boolean emailVerificationRequired = true;
    @Value("${app.auth.setup-token:}")
    private String setupToken = "";
    @Value("${app.mail.enabled:false}")
    private boolean mailEnabled;

    public AuthConfiguration configuration() {
        return new AuthConfiguration(registrationEnabled,
                !registrationEnabled && !setupToken.isBlank() && !setupState.isComplete() && appUserRepository.count() == 0,
                emailVerificationRequired, mailEnabled);
    }

    public record AuthConfiguration(boolean registrationEnabled, boolean setupAvailable,
                                    boolean emailVerificationRequired, boolean mailEnabled) {}

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public AuthResponse setup(SetupRequest request) {
        boolean alreadyComplete = setupState.lockAndIsComplete();
        if (setupToken.isBlank() || request.setupToken() == null
                || !MessageDigest.isEqual(setupToken.getBytes(StandardCharsets.UTF_8),
                request.setupToken().getBytes(StandardCharsets.UTF_8)) || alreadyComplete || appUserRepository.count() != 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Initial setup is unavailable");
        }
        setupState.complete();
        AppUserEntity user = createUser(request.username(), request.email(), request.password(), true);
        return createTokenPair(user);
    }

    @Transactional
    public RegistrationResponse register(RegisterRequest request) {
        if (!registrationEnabled) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Public registration is disabled");
        }
        AppUserEntity savedUser = createUser(request.username(), request.email(), request.password(), !emailVerificationRequired);
        if (emailVerificationRequired) emailVerificationService.issueVerificationEmail(savedUser, false);
        return new RegistrationResponse(emailVerificationRequired
                ? "Registration successful. Please verify your email address before logging in."
                : "Registration successful. You can now log in.");
    }

    private AppUserEntity createUser(String rawUsername, String rawEmail, String rawPassword, boolean verified) {
        String username = sanitizeUsername(rawUsername);
        String normalizedEmail = normalizeEmail(rawEmail);
        if (appUserRepository.existsByUsernameIgnoreCase(username)) throw RegistrationConflictException.usernameAlreadyTaken();
        if (appUserRepository.existsByEmail(normalizedEmail)) throw RegistrationConflictException.emailAlreadyRegistered();
        AppUserEntity user = new AppUserEntity();
        user.setRole(Role.USER);
        user.setUsername(username);
        user.setEmail(normalizedEmail);
        user.setPasswordHash(encodePassword(rawPassword));
        user.setEmailVerified(verified);
        return appUserRepository.saveAndFlush(user);
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        AppUserEntity user = findLoginUserForUpdate(request.username())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials"));

        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72
                || !passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid credentials");
        }

        if (emailVerificationRequired && !user.isEmailVerified()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Email address is not verified");
        }

        return createTokenPair(user);
    }

    private Optional<AppUserEntity> findLoginUserForUpdate(String usernameOrEmail) {
        String normalizedLogin = sanitizeUsername(usernameOrEmail);
        if (normalizedLogin.contains("@")) {
            return appUserRepository.findByEmailForUpdate(normalizeEmail(normalizedLogin));
        }
        return appUserRepository.findByUsernameForUpdate(normalizedLogin);
    }

    @Transactional
    public void verifyEmail(String token) {
        emailVerificationService.verify(token);
    }

    @Transactional
    public void resendVerification(String email) {
        appUserRepository.findByEmail(normalizeEmail(email))
                .filter(user -> !user.isEmailVerified())
                .ifPresent(user -> emailVerificationService.issueVerificationEmail(user, true));
    }

    @Transactional
    public void requestPasswordReset(String email) {
        appUserRepository.findByEmailForUpdate(normalizeEmail(email))
                .filter(AppUserEntity::isEmailVerified)
                .filter(user -> user.getPasswordHash() != null)
                .ifPresent(passwordResetService::issuePasswordResetEmail);
    }

    @Transactional
    public void resetPassword(String token, String newPassword) {
        AppUserEntity user = passwordResetService.consumeToken(token);
        user.setPasswordHash(encodePassword(newPassword));
        user.setTokenVersion(user.getTokenVersion() + 1);
        revokeActiveRefreshTokens(user);
    }

    @Transactional
    public AuthResponse changePassword(ChangePasswordRequest request) {
        AppUserEntity authenticatedUser = currentUserService.getCurrentUser();
        AppUserEntity user = appUserRepository.findByIdForUpdate(authenticatedUser.getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Account no longer exists"));

        if (user.getPasswordHash() == null) {
            throw PasswordChangeException.accountHasNoPassword();
        }
        if (request.currentPassword().getBytes(StandardCharsets.UTF_8).length > 72
                || !passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw PasswordChangeException.currentPasswordInvalid();
        }
        String passwordHash = encodePassword(request.newPassword());
        if (passwordEncoder.matches(request.newPassword(), user.getPasswordHash())) {
            throw PasswordChangeException.newPasswordMustDiffer();
        }

        user.setPasswordHash(passwordHash);
        user.setTokenVersion(user.getTokenVersion() + 1);
        passwordResetService.invalidateActiveTokens(user);
        revokeActiveRefreshTokens(user);
        return createTokenPair(user);
    }

    @Transactional
    public AuthResponse refresh(RefreshTokenRequest request) {
        String currentTokenHash = hashToken(request.refreshToken());
        RefreshTokenEntity tokenCandidate = refreshTokenRepository
                .findByTokenHashAndRevokedAtIsNullAndExpiresAtAfter(currentTokenHash, Instant.now())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Refresh token is invalid"));
        AppUserEntity user = appUserRepository.findByIdForUpdate(tokenCandidate.getUser().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Refresh token is invalid"));
        RefreshTokenEntity currentToken = refreshTokenRepository
                .findByTokenHashAndRevokedAtIsNullAndExpiresAtAfter(currentTokenHash, Instant.now())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Refresh token is invalid"));

        if (!user.isEmailVerified()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Email address is not verified");
        }
        String newRefreshToken = generateRefreshToken();
        String newRefreshTokenHash = hashToken(newRefreshToken);
        Instant newRefreshTokenExpiresAt = jwtService.getRefreshTokenExpiresAt();

        currentToken.setRevokedAt(Instant.now());
        currentToken.setReplacedByTokenHash(newRefreshTokenHash);

        RefreshTokenEntity replacement = new RefreshTokenEntity();
        replacement.setUser(user);
        replacement.setSessionId(currentToken.getSessionId());
        replacement.setTokenHash(newRefreshTokenHash);
        replacement.setExpiresAt(newRefreshTokenExpiresAt);
        refreshTokenRepository.save(replacement);

        return new AuthResponse(
                jwtService.createAccessToken(user, replacement.getSessionId()),
                newRefreshToken,
                jwtService.getAccessTokenExpirationSeconds(),
                newRefreshTokenExpiresAt,
                userResponse(user)
        );
    }

    @Transactional
    public void logout(RefreshTokenRequest request) {
        String hash = hashToken(request.refreshToken());
        refreshTokenRepository.findByTokenHash(hash)
                .filter(candidate -> candidate.getExpiresAt().isAfter(Instant.now()))
                .ifPresent(candidate -> {
                    appUserRepository.findByIdForUpdate(candidate.getUser().getId());
                    refreshTokenRepository.findBySessionIdAndRevokedAtIsNull(candidate.getSessionId())
                            .forEach(token -> token.setRevokedAt(Instant.now()));
                });
    }

    private AuthResponse createTokenPair(AppUserEntity user) {
        String refreshToken = generateRefreshToken();
        Instant refreshTokenExpiresAt = jwtService.getRefreshTokenExpiresAt();

        RefreshTokenEntity refreshTokenEntity = new RefreshTokenEntity();
        refreshTokenEntity.setUser(user);
        refreshTokenEntity.setSessionId(UUID.randomUUID());
        refreshTokenEntity.setTokenHash(hashToken(refreshToken));
        refreshTokenEntity.setExpiresAt(refreshTokenExpiresAt);
        refreshTokenRepository.save(refreshTokenEntity);

        return new AuthResponse(
                jwtService.createAccessToken(user, refreshTokenEntity.getSessionId()),
                refreshToken,
                jwtService.getAccessTokenExpirationSeconds(),
                refreshTokenExpiresAt,
                userResponse(user)
        );
    }

    private UserResponse userResponse(AppUserEntity user) {
        return UserResponse.from(user);
    }

    private void revokeActiveRefreshTokens(AppUserEntity user) {
        Instant now = Instant.now();
        refreshTokenRepository.findByUser_IdAndRevokedAtIsNull(user.getId()).forEach(refreshToken -> refreshToken.setRevokedAt(now));
    }

    private String encodePassword(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Password exceeds 72 UTF-8 bytes");
        }
        return passwordEncoder.encode(password);
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private String sanitizeUsername(String username) {
        return username.trim();
    }

    private String generateRefreshToken() {
        byte[] randomBytes = new byte[REFRESH_TOKEN_BYTES];
        secureRandom.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }

    private String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available", exception);
        }
    }
}
