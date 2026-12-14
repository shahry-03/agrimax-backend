package com.agrimax.ai.config;

import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;

/**
 * Shared factory for outgoing AI/STT/TTS RestClients with explicit connect and read timeouts
 * so slow or stalled external APIs never exhaust Tomcat or WebSocket worker threads.
 */
public final class AiHttpClientFactory {

    private AiHttpClientFactory() {}

    public static RestClient buildRestClient(
            String baseUrl,
            Map<String, String> defaultHeaders,
            Duration connectTimeout,
            Duration readTimeout) {

        HttpClient httpClient = HttpClient.newBuilder()
                .connectTimeout(connectTimeout)
                .build();

        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(readTimeout);

        RestClient.Builder builder = RestClient.builder()
                .requestFactory(requestFactory);

        if (baseUrl != null && !baseUrl.isBlank()) {
            builder.baseUrl(baseUrl);
        }
        if (defaultHeaders != null) {
            defaultHeaders.forEach(builder::defaultHeader);
        }
        return builder.build();
    }
}
