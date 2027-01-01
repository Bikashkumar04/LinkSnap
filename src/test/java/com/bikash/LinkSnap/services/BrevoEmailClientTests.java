package com.bikash.LinkSnap.services;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BrevoEmailClientTests {

    private static final String MOCK_KEY = "local-test-credential";
    private final ObjectMapper json = JsonMapper.builder().build();
    private final LinkedBlockingQueue<Delivery> deliveries = new LinkedBlockingQueue<>();
    private HttpServer server;
    private URI endpoint;

    @BeforeEach
    void startMockProvider() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v3/smtp/email", exchange -> {
            try (exchange) {
                JsonNode body = json.readTree(exchange.getRequestBody().readAllBytes());
                deliveries.add(new Delivery(exchange.getRequestMethod(), exchange.getRequestHeaders().getFirst("api-key"), body));
                boolean reject = body.path("subject").asString().equals("Reject");
                byte[] response = (reject ? "{\"message\":\"private-provider-detail\"}" : "{}")
                        .getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(reject ? 429 : 201, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
        endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/v3/smtp/email");
    }

    @AfterEach
    void stopMockProvider() {
        server.stop(0);
    }

    @Test
    void sendsVerificationAndPasswordResetUsingPublicUrls() throws Exception {
        var client = new BrevoEmailClient(MOCK_KEY, endpoint, Duration.ofSeconds(3));
        var service = new EmailService(null, "https://api.example.invalid/", "https://app.example.invalid/",
                "sender@example.invalid", client);
        service.sendVerificationEmail("user@example.invalid", "verify-token");
        service.sendPasswordResetEmail("user@example.invalid", "reset-token");

        Delivery verification = delivery();
        assertThat(verification.method()).isEqualTo("POST");
        assertThat(verification.key()).isEqualTo(MOCK_KEY);
        assertThat(verification.body().path("sender").path("email").asString()).isEqualTo("sender@example.invalid");
        assertThat(verification.body().path("to").path(0).path("email").asString()).isEqualTo("user@example.invalid");
        assertThat(verification.body().path("htmlContent").asString())
                .contains("https://api.example.invalid/auth/verify?token=verify-token");
        assertThat(delivery().body().path("textContent").asString())
                .contains("https://app.example.invalid/reset-password#token=reset-token");
    }

    @Test
    void reportsRejectedEmailWithoutExposingProviderResponse() {
        var client = new BrevoEmailClient(MOCK_KEY, endpoint, Duration.ofSeconds(3));
        assertThatThrownBy(() -> client.send("sender@example.invalid", "user@example.invalid", "Reject", "test-body", false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Email delivery failed.")
                .hasNoCause();
    }

    private Delivery delivery() throws InterruptedException {
        Delivery item = deliveries.poll(3, TimeUnit.SECONDS);
        assertThat(item).isNotNull();
        return item;
    }

    private record Delivery(String method, String key, JsonNode body) {}
}
