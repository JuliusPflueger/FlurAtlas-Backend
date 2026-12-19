package com.fluratlas.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.util.regex.Pattern;

@Component
@Profile("prod")
public class ProductionEmailConfigurationValidator {

    private static final Pattern EMAIL_ADDRESS = Pattern.compile(
            "^[^\\s<>@]+@[^\\s<>@]+\\.[^\\s<>@]+$"
    );

    public ProductionEmailConfigurationValidator(
            @Value("${app.resend.api-key}") String apiKey,
            @Value("${app.mail.from}") String fromAddress,
            @Value("${app.email-verification.url}") String verificationUrl,
            @Value("${app.password-reset.url}") String passwordResetUrl,
            @Value("${app.mail.enabled:false}") boolean mailEnabled
    ) {
        if (!mailEnabled) return;
        requireNotBlank("RESEND_API_KEY", apiKey);
        requireValidSender(fromAddress);
        requireHttpsUrl("EMAIL_VERIFICATION_URL", verificationUrl);
        requireHttpsUrl("PASSWORD_RESET_URL", passwordResetUrl);
    }

    private void requireNotBlank(String variableName, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(variableName + " must not be blank in production");
        }
    }

    private void requireValidSender(String value) {
        requireNotBlank("MAIL_FROM", value);
        String sender = value.strip();
        int addressStart = sender.indexOf('<');

        if (addressStart >= 0) {
            if (addressStart == 0 || !sender.endsWith(">")) {
                throw invalidSender();
            }
            sender = sender.substring(addressStart + 1, sender.length() - 1).strip();
        }

        if (!EMAIL_ADDRESS.matcher(sender).matches()) {
            throw invalidSender();
        }
    }

    private void requireHttpsUrl(String variableName, String value) {
        requireNotBlank(variableName, value);

        try {
            URI uri = URI.create(value);
            if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null) {
                throw invalidUrl(variableName);
            }
        } catch (IllegalArgumentException exception) {
            throw invalidUrl(variableName);
        }
    }

    private IllegalStateException invalidSender() {
        return new IllegalStateException(
                "MAIL_FROM must be a single email address on the verified Resend domain"
        );
    }

    private IllegalStateException invalidUrl(String variableName) {
        return new IllegalStateException(variableName + " must be an absolute HTTPS URL in production");
    }
}
