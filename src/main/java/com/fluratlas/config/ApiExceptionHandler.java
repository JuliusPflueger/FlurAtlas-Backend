package com.fluratlas.config;

import com.fluratlas.auth.AuthRateLimitExceededException;
import com.fluratlas.auth.PasswordChangeException;
import com.fluratlas.auth.RegistrationConflictException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {
    @ExceptionHandler(AuthRateLimitExceededException.class)
    ResponseEntity<ProblemDetail> rateLimit(AuthRateLimitExceededException exception) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header("Retry-After", Long.toString(exception.getRetryAfterSeconds()))
                .body(ProblemDetail.forStatus(HttpStatus.TOO_MANY_REQUESTS));
    }

    @ExceptionHandler(RegistrationConflictException.class)
    ProblemDetail registrationConflict(RegistrationConflictException exception) {
        var problem = ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, exception.getMessage());
        problem.setProperty("code", exception.getCode());
        return problem;
    }

    @ExceptionHandler(PasswordChangeException.class)
    ProblemDetail passwordChange(PasswordChangeException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }

    @ExceptionHandler({DataIntegrityViolationException.class, OptimisticLockingFailureException.class})
    ProblemDetail conflict() {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, "The data already exists or was changed.");
    }
}
