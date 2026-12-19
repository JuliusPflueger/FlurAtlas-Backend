package com.fluratlas.auth;

import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public class PasswordChangeException extends RuntimeException {

    private static final String CURRENT_PASSWORD_INVALID = "CURRENT_PASSWORD_INVALID";

    private final HttpStatus status;
    private final String code;

    private PasswordChangeException(HttpStatus status, String code, String message) {
        super(message);
        this.status = status;
        this.code = code;
    }

    public static PasswordChangeException registeredAccountRequired() {
        return new PasswordChangeException(
                HttpStatus.FORBIDDEN,
                "REGISTERED_ACCOUNT_REQUIRED",
                "A registered account is required"
        );
    }

    public static PasswordChangeException accountHasNoPassword() {
        return new PasswordChangeException(
                HttpStatus.CONFLICT,
                "ACCOUNT_HAS_NO_PASSWORD",
                "This account does not have a local password"
        );
    }

    public static PasswordChangeException currentPasswordInvalid() {
        return new PasswordChangeException(
                HttpStatus.BAD_REQUEST,
                CURRENT_PASSWORD_INVALID,
                "Current password is incorrect"
        );
    }

    public static PasswordChangeException newPasswordMustDiffer() {
        return new PasswordChangeException(
                HttpStatus.BAD_REQUEST,
                "NEW_PASSWORD_MUST_DIFFER",
                "New password must be different from the current password"
        );
    }

    public boolean isCurrentPasswordInvalid() {
        return CURRENT_PASSWORD_INVALID.equals(code);
    }
}
