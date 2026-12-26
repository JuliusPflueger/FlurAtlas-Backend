package com.fluratlas.geodata;

import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import java.io.IOException;
import java.net.URI;
import java.time.Duration;

final class PublicHttp {
    private static final int LIMIT = 6 * 1024 * 1024;
    private static final RestClient CLIENT = client(4500);

    private static RestClient client(int readTimeoutMillis) {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2500);
        factory.setReadTimeout(readTimeoutMillis);
        return RestClient.builder().requestFactory(factory).build();
    }

    static byte[] get(URI uri, String userAgent) {
        return get(uri, userAgent, CLIENT);
    }

    static byte[] get(URI uri, String userAgent, Duration readTimeout) {
        return get(uri, userAgent, client(Math.toIntExact(readTimeout.toMillis())));
    }

    private static byte[] get(URI uri, String userAgent, RestClient client) {
        return client.get().uri(uri).header("User-Agent", userAgent).exchange((request, response) -> {
            if (!response.getStatusCode().is2xxSuccessful()) {
                throw new IOException("Provider response status " + response.getStatusCode().value());
            }
            byte[] data = response.getBody().readNBytes(LIMIT + 1);
            if (data.length > LIMIT) {
                throw new IOException("Provider response exceeded size limit");
            }
            return data;
        });
    }
}
