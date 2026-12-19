package com.fluratlas.user;

import com.fluratlas.auth.AuthUseCase;
import com.fluratlas.auth.AuthRateLimiter;
import com.fluratlas.auth.PasswordChangeException;
import java.nio.charset.StandardCharsets;
import com.fluratlas.auth.dto.AuthResponse;
import com.fluratlas.auth.dto.ChangePasswordRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/account")
@RequiredArgsConstructor
public class AccountController {
    private final CurrentUserService currentUser;
    private final AppUserRepository users;
    private final PasswordEncoder passwords;
    private final AuthUseCase auth;
    private final AuthRateLimiter rateLimiter;

    @GetMapping
    public UserResponse profile() {
        return UserResponse.from(currentUser.getCurrentUser());
    }

    @PostMapping("/password")
    public AuthResponse changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        Long userId = currentUser.getCurrentUser().getId();
        rateLimiter.checkPasswordChange(userId);
        try {
            return auth.changePassword(request);
        } catch (PasswordChangeException exception) {
            rateLimiter.recordFailedPasswordChange(userId);
            throw exception;
        }
    }

    @DeleteMapping
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@Valid @RequestBody DeleteAccount request) {
        var user = users.findByIdForUpdate(currentUser.getCurrentUser().getId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
        rateLimiter.checkPasswordChange(user.getId());
        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72
                || !passwords.matches(request.password(), user.getPasswordHash())) {
            rateLimiter.recordFailedPasswordChange(user.getId());
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Invalid password");
        }
        users.delete(user);
    }

    public record DeleteAccount(@NotBlank @Size(max = 72) String password) {}
}
