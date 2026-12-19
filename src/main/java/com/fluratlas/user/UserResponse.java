package com.fluratlas.user;

public record UserResponse(Long id, String username, String email) {
    public static UserResponse from(AppUserEntity user) {
        return new UserResponse(user.getId(), user.getUsername(), user.getEmail());
    }
}
