package com.fluratlas.auth;

import lombok.Getter;

@Getter
public class RegistrationConflictException extends RuntimeException {

    private final String code;

    private RegistrationConflictException(String code, String message) {
        super(message);
        this.code = code;
    }

    public static RegistrationConflictException usernameAlreadyTaken() {
        return new RegistrationConflictException(
                "USERNAME_ALREADY_TAKEN",
                "Username is already taken"
        );
    }

    public static RegistrationConflictException emailAlreadyRegistered() {
        return new RegistrationConflictException(
                "EMAIL_ALREADY_REGISTERED",
                "Email is already registered"
        );
    }
}
