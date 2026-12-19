package com.fluratlas.auth;

public record VerificationEmailRequested(String email, String username, String token) {
}
