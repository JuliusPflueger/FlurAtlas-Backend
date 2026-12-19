package com.fluratlas.auth;

import com.fluratlas.auth.dto.AuthResponse;
import com.fluratlas.auth.dto.ChangePasswordRequest;
import com.fluratlas.user.AppUserEntity;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/account/password")
@RequiredArgsConstructor
public class AccountPasswordController {

    private final AuthUseCase authUseCase;
    private final AuthRateLimiter authRateLimiter;

    @PutMapping
    public AuthResponse changePassword(
            @Valid @RequestBody ChangePasswordRequest request,
            @AuthenticationPrincipal AppUserEntity authenticatedUser
    ) {
        authRateLimiter.checkPasswordChange(authenticatedUser.getId());
        try {
            return authUseCase.changePassword(request);
        } catch (PasswordChangeException exception) {
            if (exception.isCurrentPasswordInvalid()) {
                authRateLimiter.recordFailedPasswordChange(authenticatedUser.getId());
            }
            throw exception;
        }
    }
}
