package com.bikash.LinkSnap.controller;

import com.bikash.LinkSnap.dto.AuthResponse;
import com.bikash.LinkSnap.dto.ChangePasswordRequest;
import com.bikash.LinkSnap.dto.ForgotPasswordRequest;
import com.bikash.LinkSnap.dto.LoginRequest;
import com.bikash.LinkSnap.dto.LoginResult;
import com.bikash.LinkSnap.dto.RegisterRequest;
import com.bikash.LinkSnap.dto.ResendVerificationRequest;
import com.bikash.LinkSnap.dto.ResetPasswordRequest;
import com.bikash.LinkSnap.security.AccountManagementService;
import com.bikash.LinkSnap.security.AuthenticationService;
import com.bikash.LinkSnap.security.GoogleOAuthHandler;
import com.bikash.LinkSnap.security.RefreshCookie;

import org.springframework.security.web.csrf.CsrfToken;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;

@Slf4j
@RestController
@RequestMapping("/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthenticationService authenticationService;
    private final AccountManagementService accountManagementService;
    private final RefreshCookie refreshCookie;
    private final ObjectProvider<GoogleOAuthHandler> googleOAuth;

    @Value("${frontend.url}")
    private String frontendUrl;

    // Register a new user
    @PostMapping("/register")
    public ResponseEntity<String> register(
            @Valid @RequestBody RegisterRequest request) {

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(authenticationService.register(request));
    }

    @PostMapping("/resend-verification")
    public ResponseEntity<MessageResponse> resendVerification(
            @Valid @RequestBody ResendVerificationRequest request) {

        String message = authenticationService.resendVerificationEmail(request);
        return ResponseEntity.ok(MessageResponse.success(message));
    }

    @PostMapping("/forgot-password")
    public ResponseEntity<MessageResponse> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request) {
        String message = accountManagementService.forgotPassword(request);
        return ResponseEntity.ok(MessageResponse.success(message));
    }

    @PostMapping("/reset-password")
    public ResponseEntity<MessageResponse> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        accountManagementService.resetPassword(request);
        return accountSuccessWithClearedCookie("Password reset successfully.");
    }

    @PostMapping("/change-password")
    public ResponseEntity<MessageResponse> changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        accountManagementService.changePassword(request);
        return accountSuccessWithClearedCookie("Password changed successfully.");
    }

    @PostMapping("/logout-all")
    public ResponseEntity<MessageResponse> logoutAll() {
        accountManagementService.logoutAll();
        return accountSuccessWithClearedCookie("Signed out from all devices.");
    }

    @PostMapping("/google/link")
    public ResponseEntity<MessageResponse> linkGoogle(HttpServletRequest request, Authentication authentication) {
        GoogleOAuthHandler handler = googleOAuth.getIfAvailable();
        if (handler == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND);
        }
        handler.link(request, authentication);
        return ResponseEntity.ok(MessageResponse.success("Google account linked."));
    }

    private ResponseEntity<MessageResponse> accountSuccessWithClearedCookie(String message) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, refreshCookie.clear().toString())
                .body(MessageResponse.success(message));
    }

    public record MessageResponse(boolean success, MessageData data) {
        static MessageResponse success(String message) {
            return new MessageResponse(true, new MessageData(message));
        }
    }

    public record MessageData(String message) {}

    // Login and generate access and refresh tokens
    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(
            @Valid @RequestBody LoginRequest request) {

        LoginResult result =
                authenticationService.login(request);

        ResponseCookie cookie =
                refreshCookie.issue(result.refreshToken());

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(new AuthResponse(result.accessToken()));
    }

    // Generate a new access token and rotate refresh token
    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(
            @CookieValue(
                    name = RefreshCookie.NAME,
                    required = false
            ) String refreshToken) {

        LoginResult result =
                authenticationService.refresh(refreshToken);

        ResponseCookie cookie =
                refreshCookie.issue(result.refreshToken());

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .body(new AuthResponse(result.accessToken()));
    }

    // Logout and revoke refresh token family
    @PostMapping("/logout")
    public ResponseEntity<Void> logout(
            @CookieValue(
                    name = RefreshCookie.NAME,
                    required = false
            ) String refreshToken) {

        authenticationService.logout(refreshToken);

        ResponseCookie cookie = refreshCookie.clear();

        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookie.toString())
                .build();
    }

    // Verify user email
    @GetMapping("/verify")
    public void verifyEmail(
            @RequestParam String token,
            HttpServletResponse response)
            throws IOException {

        try {

            authenticationService.verifyEmail(token);

        } catch (IllegalArgumentException | IllegalStateException e) {

            log.warn("Email verification failed.");

            response.sendRedirect(
                    frontendUrl + "/email-verification-failed"
            );

            return;
        }

        response.sendRedirect(
                frontendUrl + "/email-verified"
        );
    }

    @GetMapping("/csrf")
    public ResponseEntity<CsrfToken> csrf(CsrfToken csrfToken) {

        return ResponseEntity.ok(csrfToken);
    }
}
