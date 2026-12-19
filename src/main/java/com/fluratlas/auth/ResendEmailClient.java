package com.fluratlas.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;

@Component
public class ResendEmailClient {

    private static final String RESEND_API_URL = "https://api.resend.com";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);

    private final RestClient restClient;
    private final String fromAddress;

    public ResendEmailClient(
            RestClient.Builder restClientBuilder,
            @Value("${app.resend.api-key}") String apiKey,
            @Value("${app.mail.from}") String fromAddress
    ) {
        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(REQUEST_TIMEOUT)
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(REQUEST_TIMEOUT);

        this.restClient = restClientBuilder
                .requestFactory(requestFactory)
                .baseUrl(RESEND_API_URL)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                .defaultHeader(HttpHeaders.USER_AGENT, "FlurAtlas-Backend")
                .build();
        this.fromAddress = fromAddress;
    }

    public void send(String to, String subject, String text, String html) {
        SendEmailRequest request = new SendEmailRequest(
                fromAddress,
                List.of(to),
                subject,
                text,
                html
        );

        restClient.post()
                .uri("/emails")
                .contentType(MediaType.APPLICATION_JSON)
                .body(request)
                .retrieve()
                .toBodilessEntity();
    }

    private record SendEmailRequest(String from, List<String> to, String subject, String text, String html) {
    }
}
