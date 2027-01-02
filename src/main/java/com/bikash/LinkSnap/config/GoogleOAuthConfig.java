package com.bikash.LinkSnap.config;

import com.bikash.LinkSnap.security.GoogleAuthenticationService;
import com.bikash.LinkSnap.security.GoogleOAuthHandler;
import com.bikash.LinkSnap.security.PublicRequestRateLimitFilter;
import com.bikash.LinkSnap.security.RefreshCookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Condition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.config.oauth2.client.CommonOAuth2Provider;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.CorsFilter;

import java.net.URI;

@Configuration(proxyBeanMethods = false)
@Conditional(GoogleOAuthConfig.GoogleCredentialsConfigured.class)
public class GoogleOAuthConfig {

    @Bean
    ClientRegistrationRepository googleClientRegistration(
            @Value("${app.google.client-id}") String clientId,
            @Value("${app.google.client-secret}") String clientSecret,
            @Value("${backend.url}") String backendUrl
    ) {
        var google = CommonOAuth2Provider.GOOGLE.getBuilder("google")
                .clientId(clientId)
                .clientSecret(clientSecret)
                .issuerUri("https://accounts.google.com")
                .tokenUri("https://oauth2.googleapis.com/token")
                // LinkSnap reads the identity from the validated ID token. Skip the UserInfo request.
                .userInfoUri(null)
                .redirectUri(backendUrl.replaceFirst("/+$", "") + "/login/oauth2/code/google")
                .scope("openid", "email", "profile")
                .build();
        return new InMemoryClientRegistrationRepository(google);
    }

    @Bean
    GoogleOAuthHandler googleOAuthHandler(
            GoogleAuthenticationService accounts,
            RefreshCookie refreshCookie,
            @Value("${app.google.frontend-callback-url}") URI frontendCallback
    ) {
        return new GoogleOAuthHandler(accounts, refreshCookie, frontendCallback);
    }

    @Bean
    @Order(1)
    SecurityFilterChain googleOAuthFilterChain(
            HttpSecurity http, ClientRegistrationRepository registrations, GoogleOAuthHandler handler,
            @Value("${app.rate-limit.auth-per-minute:0}") int authLimit
    ) throws Exception {
        var paths = PathPatternRequestMatcher.withDefaults();
        var resolver = new DefaultOAuth2AuthorizationRequestResolver(registrations, "/oauth2/authorization");
        resolver.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());

        return http
                .securityMatcher(new OrRequestMatcher(
                        paths.matcher(HttpMethod.GET, "/oauth2/authorization/google"),
                        paths.matcher(HttpMethod.GET, "/login/oauth2/code/google")
                ))
                .authorizeHttpRequests(requests -> requests.anyRequest().permitAll())
                .cors(Customizer.withDefaults())
                .addFilterAfter(new PublicRequestRateLimitFilter(authLimit, 0), CorsFilter.class)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
                .requestCache(cache -> cache.disable())
                .oauth2Login(login -> login
                        .clientRegistrationRepository(registrations)
                        .authorizedClientRepository(new LoginOnlyAuthorizedClients())
                        .authorizationEndpoint(endpoint -> endpoint.authorizationRequestResolver(resolver))
                        .successHandler(handler)
                        .failureHandler(handler))
                .build();
    }

    static class GoogleCredentialsConfigured implements Condition {

        @Override
        public boolean matches(ConditionContext context, AnnotatedTypeMetadata metadata) {
            var environment = context.getEnvironment();
            return StringUtils.hasText(environment.getProperty("app.google.client-id"))
                    && StringUtils.hasText(environment.getProperty("app.google.client-secret"));
        }
    }

    // Google is used only to verify identity. Keep LinkSnap's own refresh tokens as the session credentials.
    private static class LoginOnlyAuthorizedClients implements OAuth2AuthorizedClientRepository {

        @Override
        public <T extends OAuth2AuthorizedClient> T loadAuthorizedClient(
                String registrationId, Authentication principal, HttpServletRequest request
        ) {
            return null;
        }

        @Override
        public void saveAuthorizedClient(
                OAuth2AuthorizedClient client, Authentication principal,
                HttpServletRequest request, HttpServletResponse response
        ) {}

        @Override
        public void removeAuthorizedClient(
                String registrationId, Authentication principal,
                HttpServletRequest request, HttpServletResponse response
        ) {}
    }
}
