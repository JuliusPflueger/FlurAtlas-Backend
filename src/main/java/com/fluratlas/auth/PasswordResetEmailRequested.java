package com.fluratlas.auth;

public record PasswordResetEmailRequested(
        String email,
        String username,
        String token
) {
}
