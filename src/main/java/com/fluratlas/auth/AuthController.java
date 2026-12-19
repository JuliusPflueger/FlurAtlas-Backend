package com.fluratlas.auth;

import com.fluratlas.auth.dto.AuthResponse;
import com.fluratlas.auth.dto.ForgotPasswordRequest;
import com.fluratlas.auth.dto.LoginRequest;
import com.fluratlas.auth.dto.PasswordResetResponse;
import com.fluratlas.auth.dto.RefreshTokenRequest;
import com.fluratlas.auth.dto.RegisterRequest;
import com.fluratlas.auth.dto.RegistrationResponse;
import com.fluratlas.auth.dto.ResendVerificationRequest;
import com.fluratlas.auth.dto.ResetPasswordRequest;
import com.fluratlas.auth.dto.VerificationResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthUseCase authUseCase;
    private final AuthRateLimiter authRateLimiter;

    @GetMapping("/config")
    public AuthUseCase.AuthConfiguration configuration() {
        return authUseCase.configuration();
    }

    @PostMapping("/setup")
    @ResponseStatus(HttpStatus.CREATED)
    public AuthResponse setup(@Valid @RequestBody SetupRequest request, HttpServletRequest httpRequest) {
        authRateLimiter.checkRegistration(httpRequest.getRemoteAddr(), request.username(), request.email());
        return authUseCase.setup(request);
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public RegistrationResponse register(@Valid @RequestBody RegisterRequest request, HttpServletRequest httpRequest) {
        authRateLimiter.checkRegistration(httpRequest.getRemoteAddr(), request.username(), request.email());
        return authUseCase.register(request);
    }

    @PostMapping("/resend-verification")
    public VerificationResponse resendVerification(@Valid @RequestBody ResendVerificationRequest request, HttpServletRequest http) {
        authRateLimiter.checkPasswordResetRequest(http.getRemoteAddr(), request.email());
        authUseCase.resendVerification(request.email());
        return new VerificationResponse("If an unverified account exists, a verification email has been sent.");
    }

    @PostMapping("/verify-email")
    public VerificationResponse verifyEmail(@Valid @RequestBody VerificationRequest request) {
        authUseCase.verifyEmail(request.token());
        return new VerificationResponse("Email address verified. You can now log in.");
    }

    @PostMapping("/forgot-password")
    public PasswordResetResponse forgotPassword(@Valid @RequestBody ForgotPasswordRequest request, HttpServletRequest httpRequest) {
        authRateLimiter.checkPasswordResetRequest(httpRequest.getRemoteAddr(), request.email());
        authUseCase.requestPasswordReset(request.email());
        return new PasswordResetResponse("If an account exists, a password reset email has been sent.");
    }

    @PostMapping("/reset-password")
    public PasswordResetResponse resetPassword(@Valid @RequestBody ResetPasswordRequest request, HttpServletRequest httpRequest) {
        authRateLimiter.checkPasswordReset(httpRequest.getRemoteAddr());
        authUseCase.resetPassword(request.token(), request.newPassword());
        return new PasswordResetResponse("Password has been reset. You can now log in.");
    }

    @PostMapping("/login")
    public AuthResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest httpRequest) {
        authRateLimiter.checkLogin(request.username());
        authRateLimiter.checkLoginAddress(httpRequest.getRemoteAddr());
        try {
            return authUseCase.login(request);
        } catch (ResponseStatusException exception) {
            if (HttpStatus.UNAUTHORIZED.equals(exception.getStatusCode())) {
                authRateLimiter.recordFailedLogin(request.username());
            }
            throw exception;
        }
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@Valid @RequestBody RefreshTokenRequest request) {
        authUseCase.logout(request);
    }

    @PostMapping("/refresh")
    public AuthResponse refresh(@Valid @RequestBody RefreshTokenRequest request) {
        return authUseCase.refresh(request);
    }
    public record VerificationRequest(@NotBlank @Size(max = 160) String token) {}
}
