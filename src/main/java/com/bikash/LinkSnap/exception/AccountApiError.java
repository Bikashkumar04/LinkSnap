package com.bikash.LinkSnap.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.util.Set;

public record AccountApiError(boolean success, String message) {

    private static final Set<String> PATHS = Set.of(
            "/auth/resend-verification",
            "/auth/forgot-password",
            "/auth/reset-password",
            "/auth/change-password",
            "/auth/logout-all",
            "/auth/google/link"
    );

    public AccountApiError(String message) {
        this(false, message);
    }

    public static boolean matches(HttpServletRequest request) {
        return "POST".equals(request.getMethod()) && PATHS.contains(request.getServletPath());
    }

    public static void writeUnauthorized(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json");
        response.getWriter().write("{\"success\":false,\"message\":\"Authentication is required.\"}");
    }

    public static void writeForbidden(HttpServletResponse response) throws IOException {
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/json");
        response.getWriter().write("{\"success\":false,\"message\":\"A valid CSRF token is required.\"}");
    }
}
