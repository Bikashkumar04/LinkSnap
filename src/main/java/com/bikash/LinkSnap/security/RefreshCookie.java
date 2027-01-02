package com.bikash.LinkSnap.security;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class RefreshCookie {

    public static final String NAME = "refresh_token";

    private final boolean secure;
    private final Duration lifetime;

    public RefreshCookie(@Value("${app.cookie.secure:false}") boolean secure,
                         @Value("${app.auth.refresh-token-lifetime:P7D}") Duration lifetime) {
        if (lifetime.toSeconds() < 1) {
            throw new IllegalArgumentException("Refresh token lifetime must be at least one second.");
        }
        this.secure = secure;
        this.lifetime = lifetime;
    }

    public ResponseCookie issue(String token) {
        return build(token, lifetime);
    }

    public ResponseCookie clear() {
        return build("", Duration.ZERO);
    }

    private ResponseCookie build(String value, Duration age) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite(secure ? "None" : "Lax")
                .path("/auth")
                .maxAge(age)
                .build();
    }
}
