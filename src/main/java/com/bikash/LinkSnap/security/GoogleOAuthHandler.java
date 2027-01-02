package com.bikash.LinkSnap.security;

import com.bikash.LinkSnap.security.GoogleAuthenticationService.GoogleIdentity;
import com.bikash.LinkSnap.security.GoogleAuthenticationService.SignInResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.web.util.UriComponentsBuilder;
import org.springframework.web.util.WebUtils;

import java.io.IOException;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;

@Slf4j
public class GoogleOAuthHandler implements AuthenticationSuccessHandler, AuthenticationFailureHandler {

    private static final String PENDING_LINK = GoogleOAuthHandler.class.getName() + ".PENDING_LINK";
    private static final Duration LINK_LIFETIME = Duration.ofMinutes(5);

    private final GoogleAuthenticationService accounts;
    private final RefreshCookie refreshCookie;
    private final URI frontendCallback;

    public GoogleOAuthHandler(GoogleAuthenticationService accounts, RefreshCookie refreshCookie, URI frontendCallback) {
        if (!("https".equals(frontendCallback.getScheme()) || "http".equals(frontendCallback.getScheme()))
                || frontendCallback.getHost() == null
                || frontendCallback.getRawUserInfo() != null
                || frontendCallback.getRawFragment() != null) {
            throw new IllegalArgumentException("Google frontend callback must be an absolute HTTP(S) URL.");
        }
        this.accounts = accounts;
        this.refreshCookie = refreshCookie;
        this.frontendCallback = frontendCallback;
    }

    @Override
    public void onAuthenticationSuccess(
            HttpServletRequest request, HttpServletResponse response, Authentication authentication
    ) throws IOException {
        discardSession(request);
        try {
            if (!(authentication instanceof OAuth2AuthenticationToken google)
                    || !"google".equals(google.getAuthorizedClientRegistrationId())
                    || !(google.getPrincipal() instanceof OidcUser principal)) {
                throw new BadCredentialsException("Google OpenID Connect identity is required.");
            }

            GoogleIdentity identity = accounts.readIdentity(principal.getIdToken());
            SignInResult result = signInWithRetry(identity);
            if (result.refreshToken() == null) {
                // Store the verified identity server-side until the local account owner confirms the link.
                request.getSession().setAttribute(PENDING_LINK,
                        new PendingLink(identity, Instant.now().plus(LINK_LIFETIME)));
                redirect(response, "link-required");
                return;
            }

            response.addHeader(HttpHeaders.SET_COOKIE, refreshCookie.issue(result.refreshToken()).toString());
            redirect(response, "signed-in");
        } catch (AuthenticationException e) {
            log.info("Google sign-in failed: reason=identity_or_account_rejected");
            redirect(response, "failed");
        } catch (DataIntegrityViolationException e) {
            log.warn("Google sign-in failed: reason=account_write_conflict");
            redirect(response, "failed");
        }
    }

    @Override
    public void onAuthenticationFailure(
            HttpServletRequest request, HttpServletResponse response, AuthenticationException exception
    ) throws IOException {
        discardSession(request);
        log.info("Google sign-in failed: reason={}", callbackFailureReason(exception));
        redirect(response, "failed");
    }

    private static String callbackFailureReason(AuthenticationException exception) {
        if (!(exception instanceof OAuth2AuthenticationException oauthFailure)) {
            return "authentication_failed";
        }

        // Provider errors may be supplied via the callback URL. Only log known codes.
        String code = oauthFailure.getError().getErrorCode();
        return switch (code) {
            case "access_denied", "authorization_request_not_found", "invalid_state_parameter",
                    "invalid_client", "invalid_grant", "invalid_token_response", "invalid_id_token",
                    "invalid_nonce", "server_error", "temporarily_unavailable" -> code;
            default -> "oauth_callback_failed";
        };
    }

    public void link(HttpServletRequest request, Authentication authentication) {
        if (authentication == null || !(authentication.getPrincipal() instanceof AccountPrincipal account)) {
            throw new BadCredentialsException("Sign in to LinkSnap before linking Google.");
        }

        PendingLink pending = takePendingLink(request.getSession(false));
        if (pending == null || !pending.expiresAt().isAfter(Instant.now())) {
            throw new IllegalArgumentException("Start Google sign-in again before linking.");
        }

        try {
            accounts.link(pending.identity(), account.getUsername(), account.sessionVersion());
        } catch (DataIntegrityViolationException e) {
            throw new IllegalArgumentException("This Google account cannot be linked.");
        }
    }

    private SignInResult signInWithRetry(GoogleIdentity identity) {
        try {
            return accounts.signIn(identity);
        } catch (DataIntegrityViolationException e) {
            // The first transaction rolled back. Reread the identity or email inserted by a concurrent login.
            return accounts.signIn(identity);
        }
    }

    private static PendingLink takePendingLink(HttpSession session) {
        if (session == null) {
            return null;
        }

        synchronized (WebUtils.getSessionMutex(session)) {
            PendingLink pending = (PendingLink) session.getAttribute(PENDING_LINK);
            session.removeAttribute(PENDING_LINK);
            return pending;
        }
    }

    private static void discardSession(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
    }

    private void redirect(HttpServletResponse response, String status) throws IOException {
        String location = UriComponentsBuilder.fromUri(frontendCallback)
                .replaceQueryParam("status", status)
                .build(true)
                .toUriString();
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.sendRedirect(location);
    }

    private record PendingLink(GoogleIdentity identity, Instant expiresAt) {}
}
