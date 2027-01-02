package com.bikash.LinkSnap;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.common.HybridBinarizer;
import com.bikash.LinkSnap.security.ExpiredTokenCleanup;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Encoders;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import javax.imageio.ImageIO;
import java.io.ByteArrayInputStream;
import javax.crypto.SecretKey;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "LINKSNAP_SECURITY_TESTS", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.auth.cleanup-cron=-",
        "frontend.url=http://localhost:5173",
        "backend.url=http://localhost:8080",
        "security.jwt.expiration-time=300000",
        "spring.jpa.show-sql=false"
})
class SecurityIntegrationTests {

    private static final String ALLOWED_ORIGIN = "http://localhost:5173";
    private static final String PASSWORD = "test-password-1234";
    private static final String NEW_PASSWORD = "replacement-password-1234";
    private static final SecretKey TEST_SIGNING_KEY = Jwts.SIG.HS256.key().build();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private ExpiredTokenCleanup cleanup;

    private final HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @DynamicPropertySource
    static void requireIsolatedDatabase(DynamicPropertyRegistry properties) {
        String jdbcUrl = System.getenv("DATASOURCE_URL");
        // Cleanup tests deliberately delete expired fixtures. Require an explicit local test database.
        if (jdbcUrl == null || !jdbcUrl.matches("jdbc:postgresql://(?:localhost|127\\.0\\.0\\.1)(?::[0-9]+)?/linksnap_test(?:_[a-z0-9_]+)?")) {
            throw new IllegalArgumentException("Security tests require a local linksnap_test database.");
        }
        properties.add("spring.datasource.url", () -> jdbcUrl);
        properties.add("security.jwt.secret-key", () -> Encoders.BASE64.encode(TEST_SIGNING_KEY.getEncoded()));
    }

    @Test
    void rejectsInvalidExpiredAndDisabledAccountTokens() throws Exception {
        Account account = createAccount();
        Session session = login(account, PASSWORD);
        assertStatus(get("/url-mapping/my-links", session.accessToken()), 200);
        assertStatus(get("/url-mapping/my-links", null), 401);
        assertStatus(get("/url-mapping/my-links", "malformed-token"), 401);
        assertStatus(get("/url-mapping/my-links", signJwt(account.email(), Instant.now().minusSeconds(60), true)), 401);
        assertStatus(get("/url-mapping/my-links", signJwt(account.email(), Instant.now().plusSeconds(60), false)), 401);
        assertStatus(get("/url-mapping/my-links", signJwt(account.email(), null, true)), 401);

        jdbc.update("UPDATE app_users SET enabled = false WHERE id = ?", account.id());
        assertStatus(get("/url-mapping/my-links", session.accessToken()), 401);
        assertStatus(post("/auth/refresh", Map.of(), csrf(), session, false), 401);
    }

    @Test
    void concurrentRefreshAllowsOneRotationAndRevokesItsFamily() throws Exception {
        Account account = createAccount();
        Session contested = login(account, PASSWORD);
        Session separate = login(account, PASSWORD);
        String csrf = csrf();
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> {
                start.await();
                return post("/auth/refresh", Map.of(), csrf, contested, false);
            });
            var second = executor.submit(() -> {
                start.await();
                return post("/auth/refresh", Map.of(), csrf, contested, false);
            });
            start.countDown();
            HttpResponse<String> firstResult = first.get(15, TimeUnit.SECONDS);
            HttpResponse<String> secondResult = second.get(15, TimeUnit.SECONDS);
            assertThat(List.of(firstResult.statusCode(), secondResult.statusCode()))
                    .containsExactlyInAnyOrder(200, 401);

            Session successor = sessionFrom(firstResult.statusCode() == 200 ? firstResult : secondResult);
            cleanup.deleteExpiredTokens();
            assertStatus(post("/auth/refresh", Map.of(), csrf, successor, false), 401);
            assertStatus(post("/auth/refresh", Map.of(), csrf, separate, false), 200);
        }
    }

    @Test
    void changeAndResetRevokeAccessAndRefreshTokensAcrossDevices() throws Exception {
        Account account = createAccount();
        Session first = login(account, PASSWORD);
        Session second = login(account, PASSWORD);
        String csrf = csrf();
        var change = Map.of("currentPassword", PASSWORD, "newPassword", NEW_PASSWORD);
        assertStatus(post("/auth/change-password", change, csrf, first, true), 200);
        assertRevoked(first, csrf);
        assertRevoked(second, csrf);

        Session third = login(account, NEW_PASSWORD);
        Session fourth = login(account, NEW_PASSWORD);
        String rawResetToken = UUID.randomUUID().toString();
        insertResetToken(account.id(), rawResetToken, false);
        var reset = Map.of("token", rawResetToken, "newPassword", PASSWORD);
        assertStatus(post("/auth/reset-password", reset, csrf, null, false), 200);
        assertStatus(post("/auth/reset-password", reset, csrf, null, false), 400);
        assertRevoked(third, csrf);
        assertRevoked(fourth, csrf);
        assertStatus(get("/url-mapping/my-links", login(account, PASSWORD).accessToken()), 200);
    }

    @Test
    void onlyOwnersCanManageLinksAndViewAnalytics() throws Exception {
        Account owner = createAccount();
        Account other = createAccount();
        Session ownerSession = login(owner, PASSWORD);
        Session otherSession = login(other, PASSWORD);
        long id = insertLink(owner.id());
        insertLink(other.id());
        String link = "/url-mapping/" + id;
        String csrf = csrf();

        for (String suffix : List.of("", "/analytics", "/click-history", "/qr", "/qr-info")) {
            assertStatus(get(link + suffix, ownerSession.accessToken()), 200);
            assertStatus(get(link + suffix, otherSession.accessToken()), 404);
        }
        assertStatus(get("/url-mapping/" + Long.MAX_VALUE, otherSession.accessToken()), 404);
        assertStatus(send("PUT", link, Map.of("originalUrl", "https://other.example.invalid"), csrf,
                otherSession, true), 404);
        assertStatus(send("DELETE", link, null, csrf, otherSession, true), 404);
        assertThat(json.readTree(get(link, ownerSession.accessToken()).body()).path("originalUrl").asString())
                .isEqualTo("https://example.invalid");
        JsonNode links = json.readTree(get("/url-mapping/my-links", otherSession.accessToken()).body());
        JsonNode top = json.readTree(get("/Dashboard/top-links", otherSession.accessToken()).body());
        JsonNode stats = json.readTree(get("/Dashboard/stats", otherSession.accessToken()).body());
        assertThat(links).hasSize(1);
        assertThat(links.get(0).path("id").asLong()).isNotEqualTo(id);
        assertThat(top).hasSize(1);
        assertThat(top.get(0).path("shortCode").asString())
                .isNotEqualTo(jdbc.queryForObject("SELECT short_code FROM url_mappings WHERE id = ?", String.class, id));
        assertThat(stats.path("totalLinks").asLong()).isEqualTo(1);
    }

    @Test
    void concurrentAliasCreationIsAtomicAndAutomaticCodesAreUnique() throws Exception {
        Session session = login(createAccount(), PASSWORD);
        String alias = "alias-" + UUID.randomUUID();
        try (var executor = Executors.newFixedThreadPool(8)) {
            var requests = new ArrayList<Future<HttpResponse<String>>>();
            CountDownLatch start = new CountDownLatch(1);
            for (int index = 0; index < 8; index++) {
                requests.add(executor.submit(() -> {
                    start.await();
                    return post("/url-mapping/shorten", Map.of("originalUrl", "https://example.invalid", "customAlias", alias),
                            null, session, true);
                }));
            }
            start.countDown();
            int created = 0;
            for (var result : requests) {
                int code = result.get(15, TimeUnit.SECONDS).statusCode();
                assertThat(code).isIn(200, 409);
                if (code == 200) {
                    created++;
                }
            }
            assertThat(created).isEqualTo(1);
            assertThat(json.readTree(get("/url-mapping/my-links", session.accessToken()).body())).hasSize(1);
            assertThat(jdbc.queryForObject("SELECT count(*) FROM url_mappings WHERE short_code IS NULL",
                    Long.class)).isZero();

            var automatic = new ArrayList<Future<HttpResponse<String>>>();
            for (int index = 0; index < 8; index++) {
                automatic.add(executor.submit(() -> post("/url-mapping/shorten",
                        Map.of("originalUrl", "https://example.invalid"), null, session, true)));
            }
            var codes = new HashSet<String>();
            for (var result : automatic) {
                var response = result.get(15, TimeUnit.SECONDS);
                assertStatus(response, 200);
                assertThat(codes.add(json.readTree(response.body()).path("shortCode").asString())).isTrue();
            }
        }
    }

    @Test
    void redirectsKeepClickCountsAndHistoryConsistentAndSupportDeletion() throws Exception {
        Account account = createAccount();
        Session session = login(account, PASSWORD);
        long id = insertLink(account.id());
        String code = jdbc.queryForObject("SELECT short_code FROM url_mappings WHERE id = ?", String.class, id);
        String path = "/url-mapping/" + id;

        try (var executor = Executors.newFixedThreadPool(12)) {
            var results = new java.util.ArrayList<java.util.concurrent.Future<HttpResponse<String>>>();
            for (int index = 0; index < 24; index++) {
                results.add(executor.submit(() -> get("/" + code, null)));
            }
            for (var result : results) {
                var redirect = result.get(15, TimeUnit.SECONDS);
                assertStatus(redirect, 302);
                assertThat(redirect.headers().firstValue("Location")).contains("https://example.invalid");
            }
        }

        var analytics = json.readTree(get(path + "/analytics", session.accessToken()).body());
        assertThat(analytics.path("clickCount").asLong()).isEqualTo(24);
        var stats = json.readTree(get("/Dashboard/stats", session.accessToken()).body());
        assertThat(stats.path("totalClicks").asLong()).isEqualTo(24);
        var history = get(path + "/click-history?page=0&size=10", session.accessToken());
        assertThat(history.headers().firstValue("X-Has-Next-Page")).contains("true");
        assertThat(json.readTree(history.body())).hasSize(10);
        var last = get(path + "/click-history?page=2&size=10", session.accessToken());
        assertThat(last.headers().firstValue("X-Has-Next-Page")).contains("false");
        assertThat(json.readTree(last.body())).hasSize(4);

        assertStatus(send("PUT", path, Map.of("expiryType", "EXPIRED_NOW"), null, session, true), 200);
        assertStatus(get("/" + code, null), 410);
        assertThat(jdbc.queryForObject("SELECT click_count FROM url_mappings WHERE id = ?", Long.class, id))
                .isEqualTo(24);
        assertStatus(send("DELETE", path, null, null, session, true), 200);
        assertStatus(get("/" + code, null), 404);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM click_event WHERE url_mapping_id = ?", Long.class, id))
                .isZero();
    }

    @Test
    void validatesDestinationsAndExpiryAndReturnsDecodableQrAndPages() throws Exception {
        Session session = login(createAccount(), PASSWORD);
        String alias = "qr-" + UUID.randomUUID();
        assertStatus(post("/url-mapping/shorten", Map.of("originalUrl", "not a URL"), null, session, true), 400);
        assertStatus(post("/url-mapping/shorten",
                Map.of("originalUrl", "https://example.invalid", "customAlias", "actuator"), null, session, true), 400);
        assertStatus(post("/url-mapping/shorten",
                Map.of("originalUrl", "https://example.invalid", "expiryType", "CUSTOM"), null, session, true), 400);
        var link = post("/url-mapping/shorten",
                Map.of("originalUrl", "https://example.invalid", "customAlias", alias), null, session, true);
        assertStatus(link, 200);
        String expected = "http://localhost:8080/" + alias;
        assertThat(json.readTree(link.body()).path("shortUrl").asString()).isEqualTo(expected);
        assertStatus(post("/url-mapping/shorten", Map.of("originalUrl", "https://example.invalid/other"),
                null, session, true), 200);
        var firstPage = get("/url-mapping/my-links?page=0&size=1", session.accessToken());
        assertThat(firstPage.headers().firstValue("X-Has-Next-Page")).contains("true");
        var secondPage = get("/url-mapping/my-links?page=1&size=1", session.accessToken());
        assertThat(secondPage.headers().firstValue("X-Has-Next-Page")).contains("false");
        assertStatus(get("/url-mapping/my-links?size=101", session.accessToken()), 400);
        long id = json.readTree(secondPage.body()).get(0).path("id").asLong();
        String path = "/url-mapping/" + id;
        assertStatus(send("PUT", path, Map.of("expiryType", "CUSTOM"), null, session, true), 400);
        var qrRequest = HttpRequest.newBuilder(uri(path + "/qr"))
                .header("Authorization", "Bearer " + session.accessToken()).build();
        var qr = client.send(qrRequest, HttpResponse.BodyHandlers.ofByteArray());
        assertThat(qr.statusCode()).isEqualTo(200);
        var pixels = new BufferedImageLuminanceSource(ImageIO.read(new ByteArrayInputStream(qr.body())));
        assertThat(new MultiFormatReader().decode(new BinaryBitmap(new HybridBinarizer(pixels))).getText())
                .isEqualTo(expected);
    }

    @Test
    void exposesHealthWithoutRevealingDetailsOrSensitiveActuatorEndpoints() throws Exception {
        var apiHealth = get("/api/health", null);
        assertStatus(apiHealth, 200);
        assertThat(apiHealth.body()).isEqualTo("UP");

        var health = get("/actuator/health", null);
        assertStatus(health, 200);
        JsonNode healthBody = json.readTree(health.body());
        assertThat(healthBody.path("status").asString()).isEqualTo("UP");
        assertThat(healthBody.has("components")).isFalse();
        assertStatus(get("/actuator/health/liveness", null), 200);
        assertStatus(get("/actuator/health/readiness", null), 200);
        assertStatus(get("/actuator/env", login(createAccount(), PASSWORD).accessToken()), 403);
    }

    @Test
    void enforcesCsrfCorsAndSecureCookieConfiguration() throws Exception {
        Account account = createAccount();
        Map<String, String> credentials = Map.of("email", account.email(), "password", PASSWORD);
        assertStatus(post("/auth/login", credentials, null, null, false), 403);

        var csrfRequest = HttpRequest.newBuilder(uri("/auth/csrf")).header("Origin", ALLOWED_ORIGIN).build();
        HttpResponse<String> csrfResponse = client.send(csrfRequest, HttpResponse.BodyHandlers.ofString());
        assertStatus(csrfResponse, 200);
        assertThat(csrfResponse.headers().firstValue("Access-Control-Allow-Origin")).contains(ALLOWED_ORIGIN);
        assertThat(csrfResponse.headers().firstValue("Access-Control-Allow-Credentials")).contains("true");
        String csrf = json.readTree(csrfResponse.body()).path("token").asString();
        String csrfCookie = csrfResponse.headers().firstValue("Set-Cookie").orElseThrow();
        assertThat(csrfCookie).contains("XSRF-TOKEN=", "Path=/", "Secure", "SameSite=None")
                .doesNotContain("HttpOnly");

        var loginRequest = HttpRequest.newBuilder(uri("/auth/login"))
                .header("Origin", ALLOWED_ORIGIN)
                .header("Content-Type", "application/json")
                .header("X-XSRF-TOKEN", csrf)
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(credentials)));
        assertStatus(client.send(loginRequest.build(), HttpResponse.BodyHandlers.ofString()), 403);

        HttpResponse<String> login = client.send(loginRequest.header("Cookie", "XSRF-TOKEN=" + csrf).build(),
                HttpResponse.BodyHandlers.ofString());
        assertStatus(login, 200);
        assertThat(login.headers().firstValue("Access-Control-Allow-Origin")).contains(ALLOWED_ORIGIN);
        assertThat(login.headers().firstValue("Access-Control-Allow-Credentials")).contains("true");
        assertThat(login.headers().firstValue("Set-Cookie").orElseThrow())
                .contains("refresh_token=", "Path=/auth", "HttpOnly", "Secure", "SameSite=None");

        HttpResponse<String> allowed = preflight(ALLOWED_ORIGIN);
        assertStatus(allowed, 200);
        assertThat(allowed.headers().firstValue("Access-Control-Allow-Origin")).contains(ALLOWED_ORIGIN);
        assertThat(allowed.headers().firstValue("Access-Control-Allow-Credentials")).contains("true");
        HttpResponse<String> denied = preflight("http://other.example.invalid");
        assertStatus(denied, 403);
        assertThat(denied.headers().firstValue("Access-Control-Allow-Origin")).isEmpty();
    }

    @Test
    void cleanupRemovesExpiredTokensButRetainsUnexpiredRevocationEvidence() throws Exception {
        Account live = createAccount();
        Account expired = createAccount();
        insertVerification(live.id(), false);
        insertVerification(expired.id(), true);
        insertResetToken(live.id(), UUID.randomUUID().toString(), false);
        insertResetToken(expired.id(), UUID.randomUUID().toString(), true);
        Session original = login(live, PASSWORD);
        Session replacement = sessionFrom(post("/auth/refresh", Map.of(), csrf(), original, false));
        Session expiredSession = login(expired, PASSWORD);
        jdbc.update("UPDATE refresh_tokens SET expiry_date = now() - interval '1 minute' WHERE user_id = ?",
                expired.id());

        cleanup.deleteExpiredTokens();
        cleanup.deleteExpiredTokens();

        for (String table : List.of("verification_token", "password_reset_tokens", "refresh_tokens")) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE user_id = ?",
                    Long.class, expired.id())).isZero();
        }
        assertThat(jdbc.queryForObject("SELECT count(*) FROM verification_token WHERE user_id = ?", Long.class,
                live.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM password_reset_tokens WHERE user_id = ?", Long.class,
                live.id())).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Long.class,
                live.id())).isEqualTo(2);
        assertStatus(post("/auth/refresh", Map.of(), csrf(), expiredSession, false), 401);
        assertStatus(post("/auth/refresh", Map.of(), csrf(), original, false), 401);
        assertStatus(post("/auth/refresh", Map.of(), csrf(), replacement, false), 401);
    }

    private Account createAccount() {
        String email = UUID.randomUUID() + "@example.invalid";
        Long id = jdbc.queryForObject("""
                INSERT INTO app_users (email, password, enabled, created_at, updated_at)
                VALUES (?, ?, true, now(), now())
                RETURNING id
                """, Long.class, email, encoder.encode(PASSWORD));
        return new Account(id, email);
    }

    private long insertLink(long ownerId) {
        return jdbc.queryForObject("""
                INSERT INTO url_mappings (original_url, short_code, user_id, click_count, created_at, expiry_type)
                VALUES ('https://example.invalid', ?, ?, 0, localtimestamp, 'LIFETIME')
                RETURNING id
                """, Long.class, UUID.randomUUID().toString(), ownerId);
    }

    private void insertVerification(long userId, boolean expired) {
        jdbc.update("""
                INSERT INTO verification_token (user_id, token, created_at, expiry_date)
                VALUES (?, ?, localtimestamp, localtimestamp + (? * interval '1 minute'))
                """, userId, UUID.randomUUID().toString(), expired ? -1 : 60);
    }

    private void insertResetToken(long userId, String rawToken, boolean expired) throws Exception {
        String hash = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(rawToken.getBytes(StandardCharsets.UTF_8))
        );
        jdbc.update("""
                INSERT INTO password_reset_tokens (id, user_id, token_hash, created_at, expires_at)
                VALUES (?, ?, ?, now(), now() + (? * interval '1 minute'))
                """, UUID.randomUUID(), userId, hash, expired ? -1 : 60);
    }

    private String signJwt(String email, Instant expiry, boolean validKey) {
        SecretKey key = validKey ? TEST_SIGNING_KEY : Jwts.SIG.HS256.key().build();
        var builder = Jwts.builder().subject(email);
        if (expiry != null) {
            builder.expiration(Date.from(expiry));
        }
        return builder.signWith(key, Jwts.SIG.HS256).compact();
    }

    private void assertRevoked(Session session, String csrf) throws Exception {
        assertStatus(get("/url-mapping/my-links", session.accessToken()), 401);
        assertStatus(post("/auth/refresh", Map.of(), csrf, session, false), 401);
    }

    private Session login(Account account, String password) throws Exception {
        return sessionFrom(post("/auth/login", Map.of("email", account.email(), "password", password),
                csrf(), null, false));
    }

    private Session sessionFrom(HttpResponse<String> response) throws Exception {
        assertStatus(response, 200);
        String cookie = response.headers().firstValue("Set-Cookie").orElseThrow().split(";", 2)[0];
        return new Session(json.readTree(response.body()).path("token").asString(), cookie);
    }

    private String csrf() throws Exception {
        HttpResponse<String> response = get("/auth/csrf", null);
        assertStatus(response, 200);
        return json.readTree(response.body()).path("token").asString();
    }

    private HttpResponse<String> get(String path, String jwt) throws Exception {
        return send("GET", path, null, null, jwt == null ? null : new Session(jwt, null), jwt != null);
    }

    private HttpResponse<String> post(String path, Map<String, String> body, String csrf,
                                      Session session, boolean bearer) throws Exception {
        return send("POST", path, body, csrf, session, bearer);
    }

    private HttpResponse<String> send(String method, String path, Map<String, String> body, String csrf,
                                      Session session, boolean bearer) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(10));
        if (csrf != null) {
            request.header("X-XSRF-TOKEN", csrf);
            String cookie = "XSRF-TOKEN=" + csrf;
            if (session != null && session.refreshCookie() != null) {
                cookie += "; " + session.refreshCookie();
            }
            request.header("Cookie", cookie);
        }
        if (bearer) {
            request.header("Authorization", "Bearer " + session.accessToken());
        }
        if (body == null) {
            request.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            request.header("Content-Type", "application/json");
            request.method(method, HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> preflight(String origin) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(uri("/auth/login"))
                .header("Origin", origin)
                .header("Access-Control-Request-Method", "POST")
                .header("Access-Control-Request-Headers", "content-type,x-xsrf-token")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .timeout(Duration.ofSeconds(10))
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private static void assertStatus(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).as("%s %s", response.request().method(), response.uri().getPath())
                .isEqualTo(status);
    }

    private record Account(long id, String email) {}

    private record Session(String accessToken, String refreshCookie) {}
}
