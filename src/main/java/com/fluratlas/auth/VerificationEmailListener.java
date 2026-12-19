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
public class VerificationEmailListener {

    private final ResendEmailClient emailClient;

    @Value("${app.mail.enabled:true}")
    private boolean mailEnabled = true;

    @Value("${app.email-verification.url:http://localhost:4200/verify-email}")
    private String verificationUrl;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Async("mailTaskExecutor")
    public void sendVerificationEmail(VerificationEmailRequested event) {
        if (!mailEnabled) {
            return;
        }

        try {
            emailClient.send(
                    event.email(),
                    "Verify your email address | FlurAtlas",
                    createPlainTextBody(event),
                    "<p>" + HtmlUtils.htmlEscape(createPlainTextBody(event)).replace("\n", "<br>") + "</p>"
            );
        } catch (RestClientResponseException exception) {
            log.error(
                    "Could not send verification email via Resend: HTTP {}",
                    exception.getStatusCode().value()
            );
        } catch (RestClientException exception) {
            log.error(
                    "Could not send verification email via Resend: {}",
                    exception.getClass().getSimpleName()
            );
        }
    }

    private String createPlainTextBody(VerificationEmailRequested event) {
        return """
                Hello %s,

                Verify your email address to activate your FlurAtlas account:

                %s

                This link is only valid for a limited time.
                If you did not create an account, you can safely ignore this email.

                Your FlurAtlas team
                """.formatted(event.username(), verificationLink(event));
    }

    private String verificationLink(VerificationEmailRequested event) {
        return UriComponentsBuilder.fromUriString(verificationUrl)
                .queryParam("token", event.token())
                .build()
                .encode()
                .toUriString();
    }
}
