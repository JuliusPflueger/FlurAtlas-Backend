package com.fluratlas.auth.dto;

import com.fluratlas.user.UserResponse;

import java.time.Instant;

public record AuthResponse(
        String accessToken,
        String refreshToken,
        long expiresIn,
        Instant refreshTokenExpiresAt,
        UserResponse user
) {
}
