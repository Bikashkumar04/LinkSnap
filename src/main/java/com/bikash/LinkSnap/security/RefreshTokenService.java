package com.bikash.LinkSnap.security;

import com.bikash.LinkSnap.entity.RefreshToken;
import com.bikash.LinkSnap.entity.User;
import com.bikash.LinkSnap.repository.RefreshTokenRepository;

import lombok.RequiredArgsConstructor;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class RefreshTokenService {

    private final RefreshTokenRepository refreshTokenRepository;

    private static final SecureRandom RANDOM = new SecureRandom();

    private static final Duration TOKEN_LIFETIME =
            Duration.ofDays(7);

    // Generate refresh token during login
    @Transactional
    public String createRefreshToken(User user) {

        return issueToken(
                user,
                UUID.randomUUID().toString(),
                Instant.now().plus(TOKEN_LIFETIME)
        );
    }

    // Generate and store a new refresh token
    private String issueToken(
            User user,
            String familyId,
            Instant expiryDate) {

        String rawToken = generateRandomToken();

        RefreshToken refreshToken = RefreshToken.builder()
                .tokenHash(hashToken(rawToken))
                .user(user)
                .familyId(familyId)
                .expiryDate(expiryDate)
                .revoked(false)
                .build();

        refreshTokenRepository.save(refreshToken);

        return rawToken;
    }

    // Rotate refresh token
    @Transactional(noRollbackFor = BadCredentialsException.class)
    public RotatedToken rotateRefreshToken(String rawToken) {

        RefreshToken existingToken = refreshTokenRepository
                .findByTokenHash(hashToken(rawToken))
                .orElseThrow(() ->
                        new BadCredentialsException(
                                "Invalid refresh token"
                        ));

        // Detect reuse of a revoked token
        if (existingToken.isRevoked()) {

            refreshTokenRepository.revokeTokenFamily(
                    existingToken.getFamilyId()
            );

            throw new BadCredentialsException(
                    "Refresh token reuse detected"
            );
        }

        // Check expiration
        if (!existingToken.getExpiryDate()
                .isAfter(Instant.now())) {

            throw new BadCredentialsException(
                    "Refresh token expired"
            );
        }

        User user = existingToken.getUser();

        // Check account status
        if (!user.isEnabled()) {

            refreshTokenRepository.revokeTokenFamily(
                    existingToken.getFamilyId()
            );

            throw new BadCredentialsException(
                    "Account disabled"
            );
        }

        // Revoke the old token
        existingToken.setRevoked(true);

        refreshTokenRepository.save(existingToken);

        // Generate replacement token
        String newToken = issueToken(
                user,
                existingToken.getFamilyId(),
                existingToken.getExpiryDate()
        );

        return new RotatedToken(
                newToken,
                user.getEmail()
        );
    }

    // Revoke current login session
    @Transactional
    public void revokeRefreshToken(String rawToken) {

        refreshTokenRepository
                .findByTokenHash(hashToken(rawToken))
                .ifPresent(token ->
                        refreshTokenRepository.revokeTokenFamily(
                                token.getFamilyId()
                        ));
    }

    // Generate cryptographically secure random token
    private String generateRandomToken() {

        byte[] bytes = new byte[32];

        RANDOM.nextBytes(bytes);

        return Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(bytes);
    }

    // Hash refresh token using SHA-256
    private String hashToken(String token) {

        if (token == null || token.isBlank()) {
            throw new BadCredentialsException(
                    "Refresh token is missing"
            );
        }

        try {

            MessageDigest digest =
                    MessageDigest.getInstance("SHA-256");

            byte[] hash = digest.digest(
                    token.getBytes(StandardCharsets.UTF_8)
            );

            return HexFormat.of().formatHex(hash);

        } catch (NoSuchAlgorithmException e) {

            throw new IllegalStateException(
                    "SHA-256 algorithm unavailable", e
            );
        }
    }

    public record RotatedToken(
            String refreshToken,
            String email
    ) {}
}