package com.fluratlas.auth;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriComponentsBuilder;

@Slf4j
@Component
@RequiredArgsConstructor
public class PasswordResetEmailListener {

    private final ResendEmailClient emailClient;

    @Value("${app.mail.enabled:true}")
    private boolean mailEnabled = true;

    @Value("${app.password-reset.url:http://localhost:4200/reset-password}")
    private String passwordResetUrl;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Async("mailTaskExecutor")
    public void sendPasswordResetEmail(PasswordResetEmailRequested event) {
        if (!mailEnabled) {
            return;
        }

        try {
            emailClient.send(
                    event.email(),
                    "Reset your password | FlurAtlas",
                    createPlainTextBody(event),
                    "<p>" + HtmlUtils.htmlEscape(createPlainTextBody(event)).replace("\n", "<br>") + "</p>"
            );
        } catch (RestClientResponseException exception) {
            log.error(
                    "Could not send password reset email via Resend: HTTP {}",
                    exception.getStatusCode().value()
            );
        } catch (RestClientException exception) {
            log.error(
                    "Could not send password reset email via Resend: {}",
                    exception.getClass().getSimpleName()
            );
        }
    }

    private String createPlainTextBody(PasswordResetEmailRequested event) {
        return """
                Hello %s,

                Use this link to set a new password for your FlurAtlas account:

                %s

                This link is only valid for a limited time and can only be used once.
                If you did not request a new password, you can safely ignore this email.

                Your FlurAtlas team
                """.formatted(event.username(), passwordResetLink(event));
    }

    private String passwordResetLink(PasswordResetEmailRequested event) {
        return UriComponentsBuilder.fromUriString(passwordResetUrl)
                .queryParam("token", event.token())
                .build()
                .encode()
                .toUriString();
    }
}
