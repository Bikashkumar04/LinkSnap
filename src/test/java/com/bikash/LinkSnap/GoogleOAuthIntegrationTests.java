package com.bikash.LinkSnap;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.jsonwebtoken.Jwts;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.ObjectMapper;

import javax.sql.DataSource;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledIfEnvironmentVariable(named = "LINKSNAP_SECURITY_TESTS", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "app.google.client-id=linksnap-test-client",
        "app.google.client-secret=mock-provider-placeholder",
        "app.google.frontend-callback-url=http://localhost:5173/auth/google/callback",
        "app.auth.cleanup-cron=-",
        "frontend.url=http://localhost:5173",
        "backend.url=https://api.example.invalid",
        "spring.jpa.show-sql=false"
})
@Import(GoogleOAuthIntegrationTests.ProviderConfig.class)
class GoogleOAuthIntegrationTests {

    private static final String CLIENT_ID = "linksnap-test-client";
    private static final String PASSWORD = "local-test-password";
    private static final String CALLBACK = "http://localhost:5173/auth/google/callback";
    private static final String GOOGLE_REDIRECT_URI = "https://api.example.invalid/login/oauth2/code/google";
    private static MockGoogle google;

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private ObjectMapper json;

    @Autowired
    private PasswordEncoder encoder;

    @Autowired
    private DataSource dataSource;

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @DynamicPropertySource
    static void configureTestDatabase(DynamicPropertyRegistry properties) {
        SecurityIntegrationTests.requireIsolatedDatabase(properties);
    }

    @AfterAll
    static void stopProvider() {
        if (google != null) {
            google.close();
        }
    }

    @Test
    void createsOAuthOnlyAccountAndUsesExistingRefreshFlow() throws Exception {
        String email = newEmail();
        String subject = UUID.randomUUID().toString();
        OAuthRequest oauth = begin();
        assertThat(oauth.scope()).containsExactlyInAnyOrder("openid", "email", "profile");

        var callback = complete(oauth, subject, email, true, oauth.state(), oauth.nonce());
        assertRedirect(callback, "signed-in");
        String refresh = cookie(callback, "refresh_token");
        assertThat(callback.headers().allValues("Set-Cookie")).anySatisfy(value ->
                assertThat(value).contains("refresh_token=", "HttpOnly", "Secure", "SameSite=None", "Path=/auth"));
        assertThat(callback.headers().firstValue("Location").orElseThrow()).doesNotContain(refresh);
        assertThat(count("SELECT count(*) FROM app_users WHERE email = ? AND enabled AND password IS NULL", email))
                .isEqualTo(1);
        assertThat(count("SELECT count(*) FROM oauth_accounts WHERE provider = 'GOOGLE' AND provider_user_id = ?",
                subject)).isEqualTo(1);

        assertStatus(post("/auth/refresh", Map.of(), refresh, null, false), 403);
        var rotated = post("/auth/refresh", Map.of(), refresh, null, true);
        assertStatus(rotated, 200);
        assertThat(cookie(rotated, "refresh_token")).isNotEqualTo(refresh);
        String accessToken = json.readTree(rotated.body()).path("token").asString();
        assertStatus(get("/url-mapping/my-links", null, accessToken), 200);
        assertStatus(post("/auth/login", Map.of("email", email, "password", PASSWORD), null, null, true), 401);
        var forgot = post("/auth/forgot-password", Map.of("email", email), null, null, true);
        assertStatus(forgot, 200);
        assertThat(forgot.body()).isEqualTo(
                post("/auth/forgot-password", Map.of("email", newEmail()), null, null, true).body());
        assertThat(count("""
                SELECT count(*) FROM password_reset_tokens token
                JOIN app_users account ON account.id = token.user_id WHERE account.email = ?
                """, email)).isZero();
        assertStatus(post("/auth/change-password", Map.of("currentPassword", PASSWORD, "newPassword", "another-pass"),
                null, accessToken, true), 400);

        String changedGoogleEmail = newEmail();
        assertRedirect(signIn(subject, changedGoogleEmail), "signed-in");
        assertThat(count("SELECT count(*) FROM app_users WHERE email = ?", changedGoogleEmail)).isZero();
        assertThat(count("SELECT count(*) FROM app_users WHERE email = ?", email)).isEqualTo(1);
    }

    @Test
    void rejectsUnverifiedEmailAndInvalidStateOrNonce() throws Exception {
        String email = newEmail();
        String subject = UUID.randomUUID().toString();
        OAuthRequest unverified = begin();
        assertNoRefresh(complete(unverified, subject, email, false, unverified.state(), unverified.nonce()), "failed");

        OAuthRequest wrongState = begin();
        assertNoRefresh(complete(wrongState, subject, email, true, "incorrect-state", wrongState.nonce()), "failed");

        OAuthRequest wrongNonce = begin();
        assertNoRefresh(complete(wrongNonce, subject, email, true, wrongNonce.state(), "incorrect-nonce"), "failed");

        assertThat(count("SELECT count(*) FROM app_users WHERE email = ?", email)).isZero();
        assertThat(count("SELECT count(*) FROM oauth_accounts WHERE provider_user_id = ?", subject)).isZero();
    }

    @Test
    void rejectsCallbacksWithMissingSessionOrRejectedAuthorizationCode() throws Exception {
        OAuthRequest request = begin();
        String path = "/login/oauth2/code/google?code=invalid-code&state=" + request.state();

        assertNoRefresh(get(path, null, null), "failed");
        assertNoRefresh(get(path, request.cookie(), null), "failed");
    }

    @Test
    void requiresExplicitLinkByTheMatchingLocalAccount() throws Exception {
        String email = newEmail();
        String otherEmail = newEmail();
        long owner = createLocalAccount(email);
        createLocalAccount(otherEmail);
        String subject = UUID.randomUUID().toString();
        String jwt = login(email);
        String otherJwt = login(otherEmail);

        var collision = signIn(subject, email);
        assertNoRefresh(collision, "link-required");
        String proof = cookie(collision, "JSESSIONID");
        assertThat(count("SELECT count(*) FROM oauth_accounts WHERE provider_user_id = ?", subject)).isZero();
        assertStatus(get("/url-mapping/my-links", proof, null), 401);
        assertStatus(post("/auth/google/link", Map.of(), proof, null, true), 401);
        assertStatus(post("/auth/google/link", Map.of(), proof, jwt, false), 403);
        assertStatus(post("/auth/google/link", Map.of(), proof, otherJwt, true), 400);
        assertStatus(post("/auth/google/link", Map.of(), proof, jwt, true), 400);

        var retry = signIn(subject, email);
        assertNoRefresh(retry, "link-required");
        String freshProof = cookie(retry, "JSESSIONID");
        assertStatus(post("/auth/google/link", Map.of(), freshProof, jwt, true), 200);
        assertStatus(post("/auth/google/link", Map.of(), freshProof, jwt, true), 400);
        assertThat(count("SELECT count(*) FROM oauth_accounts WHERE user_id = ?", owner)).isEqualTo(1);
        assertRedirect(signIn(subject, email), "signed-in");
        assertThat(login(email)).isNotBlank();

        var secondIdentity = signIn(UUID.randomUUID().toString(), email);
        assertNoRefresh(secondIdentity, "link-required");
        assertStatus(post("/auth/google/link", Map.of(), cookie(secondIdentity, "JSESSIONID"), jwt, true), 400);
        assertThat(count("SELECT count(*) FROM oauth_accounts WHERE user_id = ?", owner)).isEqualTo(1);
    }

    @Test
    void rejectsDisabledLocalAndLinkedAccounts() throws Exception {
        String localEmail = newEmail();
        long id = createLocalAccount(localEmail);
        jdbc.update("UPDATE app_users SET enabled = false WHERE id = ?", id);
        assertNoRefresh(signIn(UUID.randomUUID().toString(), localEmail), "failed");

        String linkedEmail = newEmail();
        String subject = UUID.randomUUID().toString();
        assertRedirect(signIn(subject, linkedEmail), "signed-in");
        jdbc.update("UPDATE app_users SET enabled = false WHERE email = ?", linkedEmail);
        assertNoRefresh(signIn(subject, linkedEmail), "failed");
    }

    @Test
    void concurrentCallbacksCannotCreateDuplicateProviderIdentities() throws Exception {
        String subject = UUID.randomUUID().toString();
        String firstEmail = newEmail();
        String secondEmail = newEmail();
        OAuthRequest first = begin();
        OAuthRequest second = begin();
        CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var firstResult = executor.submit(() -> {
                start.await();
                return complete(first, subject, firstEmail, true, first.state(), first.nonce());
            });
            var secondResult = executor.submit(() -> {
                start.await();
                return complete(second, subject, secondEmail, true, second.state(), second.nonce());
            });
            start.countDown();
            assertRedirect(firstResult.get(15, TimeUnit.SECONDS), "signed-in");
            assertRedirect(secondResult.get(15, TimeUnit.SECONDS), "signed-in");
        }
        assertThat(count("SELECT count(*) FROM oauth_accounts WHERE provider_user_id = ?", subject)).isEqualTo(1);
        assertThat(count("SELECT count(*) FROM app_users WHERE email IN (?, ?)", firstEmail, secondEmail))
                .isEqualTo(1);
    }

    @Test
    void flywayUpgradesExistingAccountsFromVersionFour() {
        String schema = "oauth_upgrade_" + UUID.randomUUID().toString().replace("-", "");
        Flyway.configure().dataSource(dataSource).schemas(schema).target("4").load().migrate();
        String oldEmail = newEmail();
        String passwordHash = encoder.encode(PASSWORD);
        jdbc.update("INSERT INTO " + schema + ".app_users (email, password, enabled, created_at, updated_at) "
                + "VALUES (?, ?, true, now(), now())", oldEmail, passwordHash);

        Flyway upgraded = Flyway.configure().dataSource(dataSource).schemas(schema).target("5").load();
        upgraded.migrate();
        assertThat(upgraded.info().current().getVersion().getVersion()).isEqualTo("5");
        assertThat(jdbc.queryForObject("SELECT password FROM " + schema + ".app_users WHERE email = ?",
                String.class, oldEmail)).isEqualTo(passwordHash);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema + ".oauth_accounts", Long.class)).isZero();
    }

    private OAuthRequest begin() throws Exception {
        var response = get("/oauth2/authorization/google", null, null);
        assertStatus(response, 302);
        URI destination = URI.create(response.headers().firstValue("Location").orElseThrow());
        assertThat(destination.toString()).startsWith(google.issuer() + "/authorize?");
        Map<String, String> query = decodeParameters(destination.getRawQuery());
        assertThat(query.get("state")).isNotBlank();
        assertThat(query.get("nonce")).isNotBlank();
        assertThat(query.get("code_challenge")).isNotBlank();
        assertThat(query.get("redirect_uri")).isEqualTo(GOOGLE_REDIRECT_URI);
        return new OAuthRequest(cookie(response, "JSESSIONID"), query.get("state"), query.get("nonce"),
                Arrays.asList(query.get("scope").split(" ")));
    }

    private HttpResponse<String> signIn(String subject, String email) throws Exception {
        OAuthRequest request = begin();
        return complete(request, subject, email, true, request.state(), request.nonce());
    }

    private HttpResponse<String> complete(
            OAuthRequest request, String subject, String email, boolean verified, String state, String nonce
    ) throws Exception {
        String code = google.issueCode(subject, email, verified, nonce);
        return get("/login/oauth2/code/google?code=" + code + "&state=" + state, request.cookie(), null);
    }

    private long createLocalAccount(String email) {
        return jdbc.queryForObject("""
                INSERT INTO app_users (email, password, enabled, created_at, updated_at)
                VALUES (?, ?, true, now(), now()) RETURNING id
                """, Long.class, email, encoder.encode(PASSWORD));
    }

    private String login(String email) throws Exception {
        var response = post("/auth/login", Map.of("email", email, "password", PASSWORD), null, null, true);
        assertStatus(response, 200);
        return json.readTree(response.body()).path("token").asString();
    }

    private long count(String sql, Object... values) {
        return jdbc.queryForObject(sql, Long.class, values);
    }

    private HttpResponse<String> get(String path, String cookie, String jwt) throws Exception {
        var request = HttpRequest.newBuilder(uri(path)).GET().timeout(Duration.ofSeconds(10));
        headers(request, cookie, jwt);
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(
            String path, Map<String, String> body, String cookies, String jwt, boolean csrf
    ) throws Exception {
        var request = HttpRequest.newBuilder(uri(path)).timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body)));
        if (csrf) {
            var csrfResponse = get("/auth/csrf", null, null);
            assertStatus(csrfResponse, 200);
            request.header("X-XSRF-TOKEN", json.readTree(csrfResponse.body()).path("token").asString());
            String csrfCookie = cookie(csrfResponse, "XSRF-TOKEN");
            cookies = cookies == null ? csrfCookie : cookies + "; " + csrfCookie;
        }
        headers(request, cookies, jwt);
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private static void headers(HttpRequest.Builder request, String cookie, String jwt) {
        if (cookie != null) {
            request.header("Cookie", cookie);
        }
        if (jwt != null) {
            request.header("Authorization", "Bearer " + jwt);
        }
    }

    private static String newEmail() {
        return UUID.randomUUID() + "@example.invalid";
    }

    private static String cookie(HttpResponse<String> response, String name) {
        return response.headers().allValues("Set-Cookie").stream()
                .filter(value -> value.startsWith(name + "="))
                .findFirst()
                .orElseThrow()
                .split(";", 2)[0];
    }

    private static void assertStatus(HttpResponse<String> response, int status) {
        assertThat(response.statusCode()).as("%s %s", response.request().method(), response.uri().getPath())
                .isEqualTo(status);
    }

    private static void assertRedirect(HttpResponse<String> response, String status) {
        assertStatus(response, 302);
        assertThat(response.headers().firstValue("Location")).contains(CALLBACK + "?status=" + status);
    }

    private static void assertNoRefresh(HttpResponse<String> response, String status) {
        assertRedirect(response, status);
        assertThat(response.headers().allValues("Set-Cookie")).noneMatch(value -> value.startsWith("refresh_token="));
    }

    private static Map<String, String> decodeParameters(String query) {
        Map<String, String> parameters = new HashMap<>();
        for (String parameter : query.split("&")) {
            String[] pair = parameter.split("=", 2);
            parameters.put(URLDecoder.decode(pair[0], StandardCharsets.UTF_8),
                    URLDecoder.decode(pair[1], StandardCharsets.UTF_8));
        }
        return parameters;
    }

    private record OAuthRequest(String cookie, String state, String nonce, List<String> scope) {}

    @TestConfiguration(proxyBeanMethods = false)
    static class ProviderConfig {

        @Bean
        @Primary
        ClientRegistrationRepository mockGoogleRegistration(
                @Qualifier("googleClientRegistration") ClientRegistrationRepository registrations
        ) throws IOException {
            ClientRegistration production = registrations.findByRegistrationId("google");
            assertThat(production.getProviderDetails().getTokenUri()).isEqualTo("https://oauth2.googleapis.com/token");
            assertThat(production.getProviderDetails().getUserInfoEndpoint().getUri()).isNull();

            google = new MockGoogle();
            String issuer = google.issuer();
            return new InMemoryClientRegistrationRepository(ClientRegistration.withClientRegistration(production)
                    .issuerUri(issuer)
                    .authorizationUri(issuer + "/authorize")
                    .tokenUri(issuer + "/token")
                    .jwkSetUri(issuer + "/keys")
                    .build());
        }
    }

    private static class MockGoogle implements AutoCloseable {

        private static final String KEY_ID = "mock-google-key";

        private final HttpServer server;
        private final KeyPair key = Jwts.SIG.RS256.keyPair().build();
        private final Map<String, String> codes = new ConcurrentHashMap<>();

        MockGoogle() throws IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/token", this::exchangeCode);
            server.createContext("/keys", this::keys);
            server.start();
        }

        String issuer() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        String issueCode(String subject, String email, boolean verified, String nonce) {
            Instant now = Instant.now();
            String idToken = Jwts.builder().header().keyId(KEY_ID).and()
                    .issuer(issuer())
                    .subject(subject)
                    .audience().add(CLIENT_ID).and()
                    .issuedAt(Date.from(now))
                    .expiration(Date.from(now.plusSeconds(60)))
                    .claim("email", email)
                    .claim("email_verified", verified)
                    .claim("nonce", nonce)
                    .signWith(key.getPrivate(), Jwts.SIG.RS256)
                    .compact();
            String code = UUID.randomUUID().toString();
            codes.put(code, idToken);
            return code;
        }

        private void exchangeCode(HttpExchange exchange) throws IOException {
            try (exchange) {
                String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                Map<String, String> form = decodeParameters(body);
                String idToken = codes.remove(form.get("code"));
                if (idToken == null || form.get("code_verifier") == null
                        || !GOOGLE_REDIRECT_URI.equals(form.get("redirect_uri"))) {
                    sendJson(exchange, 400, "{\"error\":\"invalid_grant\"}");
                    return;
                }
                sendJson(exchange, 200, """
                        {"access_token":"mock-google-access","token_type":"Bearer","expires_in":60,"id_token":"%s"}
                        """.formatted(idToken));
            }
        }

        private void keys(HttpExchange exchange) throws IOException {
            try (exchange) {
                RSAPublicKey publicKey = (RSAPublicKey) key.getPublic();
                sendJson(exchange, 200, """
                        {"keys":[{"kty":"RSA","use":"sig","alg":"RS256","kid":"%s","n":"%s","e":"%s"}]}
                        """.formatted(KEY_ID, encodeUnsigned(publicKey.getModulus()),
                        encodeUnsigned(publicKey.getPublicExponent())));
            }
        }

        private static String encodeUnsigned(BigInteger integer) {
            byte[] bytes = integer.toByteArray();
            byte[] unsigned = bytes[0] == 0 ? Arrays.copyOfRange(bytes, 1, bytes.length) : bytes;
            return Base64.getUrlEncoder().withoutPadding().encodeToString(unsigned);
        }

        private static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
            byte[] content = json.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, content.length);
            exchange.getResponseBody().write(content);
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }
}
