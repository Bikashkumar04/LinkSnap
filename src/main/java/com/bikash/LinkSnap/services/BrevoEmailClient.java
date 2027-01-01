package com.bikash.LinkSnap.services;

import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Slf4j
final class BrevoEmailClient {

    private static final URI ENDPOINT = URI.create("https://api.brevo.com/v3/smtp/email");
    private final RestClient client;
    private final URI endpoint;

    BrevoEmailClient(String apiKey) {
        this(apiKey, ENDPOINT, Duration.ofSeconds(5));
    }

    BrevoEmailClient(String apiKey, URI endpoint, Duration timeout) {
        if (apiKey.isBlank()) {
            throw new IllegalArgumentException("BREVO_API_KEY is required when MAIL_TRANSPORT is brevo.");
        }
        HttpClient http = HttpClient.newBuilder().connectTimeout(timeout).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(timeout);
        this.client = RestClient.builder()
                .requestFactory(factory)
                .defaultHeader("api-key", apiKey)
                .build();
        this.endpoint = endpoint;
    }

    void send(String from, String to, String subject, String content, boolean html) {
        Map<String, Object> body = Map.of(
                "sender", Map.of("name", "LinkSnap", "email", from),
                "to", List.of(Map.of("email", to)),
                "subject", subject,
                html ? "htmlContent" : "textContent", content
        );
        try {
            client.post().uri(endpoint).contentType(MediaType.APPLICATION_JSON).body(body)
                    .exchange((request, response) -> {
                        int status = response.getStatusCode().value();
                        if (status < 200 || status >= 300) {
                            // Provider responses may echo request data. Record only the status.
                            log.warn("Brevo rejected a transactional email (HTTP {})", status);
                            throw new IllegalStateException("Email delivery failed.");
                        }
                        return null;
                    });
        } catch (RestClientException e) {
            log.warn("Brevo HTTP request failed ({})", e.getClass().getSimpleName());
            throw new IllegalStateException("Email delivery failed.");
        }
    }
}
