package com.fluratlas.geodata;

import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import java.io.IOException;
import java.net.URI;

final class PublicHttp {
    private static final int LIMIT = 6 * 1024 * 1024;
    private static final RestClient CLIENT;

    static {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(2500);
        factory.setReadTimeout(4500);
        CLIENT = RestClient.builder().requestFactory(factory).build();
    }

    static byte[] get(URI uri, String userAgent) {
        return CLIENT.get().uri(uri).header("User-Agent", userAgent).exchange((request, response) -> {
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
