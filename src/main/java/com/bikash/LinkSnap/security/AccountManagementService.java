package com.bikash.LinkSnap.security;

import com.bikash.LinkSnap.dto.ChangePasswordRequest;
import com.bikash.LinkSnap.dto.ForgotPasswordRequest;
import com.bikash.LinkSnap.dto.ResetPasswordRequest;
import com.bikash.LinkSnap.entity.PasswordResetToken;
import com.bikash.LinkSnap.entity.User;
import com.bikash.LinkSnap.repository.PasswordResetTokenRepository;
import com.bikash.LinkSnap.repository.UserRepository;
import com.bikash.LinkSnap.services.EmailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.keygen.KeyGenerators;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class AccountManagementService {

    private static final Duration RESET_LIFETIME = Duration.ofMinutes(30);
    private static final Duration RESET_COOLDOWN = Duration.ofSeconds(60);
    private static final String GENERIC_RESET_RESPONSE =
            "If your account is eligible, a password reset email will be sent.";

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository passwordResetTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final RefreshTokenService refreshTokenService;

    @Transactional
    public String forgotPassword(ForgotPasswordRequest request) {
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmailForUpdate(email).orElse(null);
        if (user == null || !user.isEnabled() || user.getPassword() == null) {
            return GENERIC_RESET_RESPONSE;
        }

        Instant now = Instant.now();
        PasswordResetToken token = passwordResetTokenRepository.findByUserId(user.getId())
                .orElseGet(PasswordResetToken::new);
        if (token.getCreatedAt() != null && token.getCreatedAt().plus(RESET_COOLDOWN).isAfter(now)) {
            return GENERIC_RESET_RESPONSE;
        }

        String rawToken = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(KeyGenerators.secureRandom(32).generateKey());
        token.setUserId(user.getId());
        token.setTokenHash(hashToken(rawToken));
        token.setCreatedAt(now);
        token.setExpiresAt(now.plus(RESET_LIFETIME));
        passwordResetTokenRepository.saveAndFlush(token);

        try {
            emailService.sendPasswordResetEmail(user.getEmail(), rawToken);
            log.info("Password reset email sent for user ID: {}", user.getId());
        } catch (IllegalStateException e) {
            // Keep the prior reset link usable if the replacement could not be sent.
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        }
        return GENERIC_RESET_RESPONSE;
    }

    @Transactional
    public void resetPassword(ResetPasswordRequest request) {
        validatePasswordLength(request.newPassword());
        String tokenHash = hashToken(request.token());
        User user = passwordResetTokenRepository.findUserIdByTokenHash(tokenHash)
                .flatMap(userRepository::findByIdForUpdate)
                .filter(User::isEnabled)
                .filter(account -> account.getPassword() != null)
                .orElseThrow(AccountManagementService::invalidResetToken);

        // The token may have been used or replaced while this request waited for the account lock.
        passwordResetTokenRepository.findByUserId(user.getId())
                .filter(token -> tokenHash.equals(token.getTokenHash()))
                .filter(token -> token.getExpiresAt().isAfter(Instant.now()))
                .orElseThrow(AccountManagementService::invalidResetToken);

        updatePassword(user, request.newPassword());
        log.info("Password reset for user ID: {}", user.getId());
    }

    @Transactional
    public void changePassword(ChangePasswordRequest request) {
        validatePasswordLength(request.currentPassword());
        validatePasswordLength(request.newPassword());
        User user = lockCurrentAccount();
        if (user.getPassword() == null) {
            throw new IllegalArgumentException("This account signs in with Google.");
        }
        if (!passwordEncoder.matches(request.currentPassword(), user.getPassword())) {
            throw new IllegalArgumentException("Current password is incorrect.");
        }

        updatePassword(user, request.newPassword());
        log.info("Password changed for user ID: {}", user.getId());
    }

    @Transactional
    public void logoutAll() {
        User user = lockCurrentAccount();
        revokeSessions(user);
        log.info("All sessions revoked for user ID: {}", user.getId());
    }

    private User lockCurrentAccount() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !(authentication.getPrincipal() instanceof AccountPrincipal account)) {
            throw new BadCredentialsException("Invalid session");
        }

        return userRepository.findByEmailForUpdate(account.getUsername())
                .filter(User::isEnabled)
                .filter(user -> user.getSessionVersion() == account.sessionVersion())
                .orElseThrow(() -> new BadCredentialsException("Invalid session"));
    }

    private void updatePassword(User user, String newPassword) {
        user.setPassword(passwordEncoder.encode(newPassword));
        passwordResetTokenRepository.findByUserId(user.getId())
                .ifPresent(passwordResetTokenRepository::delete);
        revokeSessions(user);
    }

    private void revokeSessions(User user) {
        user.setSessionVersion(user.getSessionVersion() + 1);
        refreshTokenService.revokeAllUserTokens(user.getId());
    }

    private static IllegalArgumentException invalidResetToken() {
        return new IllegalArgumentException("Reset token is invalid or expired.");
    }

    static void validatePasswordLength(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Password must not exceed 72 bytes.");
        }
    }

    private static String hashToken(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", e);
        }
    }
}
