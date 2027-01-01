package com.bikash.LinkSnap.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public class PublicRequestRateLimitFilter extends OncePerRequestFilter {

    private static final int MAX_CLIENTS = 10_000;
    private static final Set<String> AUTH_POSTS = Set.of(
            "/auth/register", "/auth/login", "/auth/refresh", "/auth/logout",
            "/auth/resend-verification", "/auth/forgot-password", "/auth/reset-password"
    );
    private static final Set<String> AUTH_GETS = Set.of(
            "/auth/verify", "/auth/csrf", "/oauth2/authorization/google", "/login/oauth2/code/google"
    );

    private final int authLimit;
    private final int redirectLimit;
    private final Clock clock;
    private final Map<String, Integer> authRequests = new HashMap<>();
    private final Map<String, Integer> redirects = new HashMap<>();
    private long activeMinute = -1;

    public PublicRequestRateLimitFilter(int authLimit, int redirectLimit) {
        this(authLimit, redirectLimit, Clock.systemUTC());
    }

    PublicRequestRateLimitFilter(int authLimit, int redirectLimit, Clock clock) {
        this.authLimit = authLimit;
        this.redirectLimit = redirectLimit;
        this.clock = clock;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String path = request.getServletPath();
        String method = request.getMethod();
        boolean auth = ("POST".equals(method) && AUTH_POSTS.contains(path))
                || ("GET".equals(method) && AUTH_GETS.contains(path));
        boolean redirect = "GET".equals(method) && path.length() > 1 && path.indexOf('/', 1) == -1;
        int limit = auth ? authLimit : redirect ? redirectLimit : 0;
        long now = clock.instant().getEpochSecond();
        if (limit > 0 && !allow(auth ? authRequests : redirects, request.getRemoteAddr(), limit, now / 60)) {
            response.setStatus(429);
            response.setHeader("Retry-After", Long.toString(60 - now % 60));
            response.setHeader("Cache-Control", "no-store");
            response.setContentType("application/json");
            response.getWriter().write("{\"success\":false,\"message\":\"Too many requests. Try again shortly.\"}");
            return;
        }
        chain.doFilter(request, response);
    }

    private synchronized boolean allow(Map<String, Integer> requests, String client, int limit, long minute) {
        if (minute > activeMinute) {
            authRequests.clear();
            redirects.clear();
            activeMinute = minute;
        }
        Integer used = requests.get(client);
        if ((used == null && requests.size() >= MAX_CLIENTS) || (used != null && used >= limit)) {
            return false;
        }
        requests.put(client, used == null ? 1 : used + 1);
        return true;
    }
}
