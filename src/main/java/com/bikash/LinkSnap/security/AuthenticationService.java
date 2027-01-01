package com.bikash.LinkSnap.security;

import com.bikash.LinkSnap.dto.LoginRequest;
import com.bikash.LinkSnap.dto.RegisterRequest;
import com.bikash.LinkSnap.dto.ResendVerificationRequest;
import com.bikash.LinkSnap.entity.User;
import com.bikash.LinkSnap.entity.VerificationToken;
import com.bikash.LinkSnap.repository.UserRepository;
import com.bikash.LinkSnap.repository.VerificationTokenRepository;
import com.bikash.LinkSnap.services.EmailService;
import com.bikash.LinkSnap.dto.LoginResult;
import org.springframework.security.authentication.BadCredentialsException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.Locale;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthenticationService {

    private static final int VERIFICATION_EXPIRY_HOURS = 24;
    private static final int RESEND_COOLDOWN_SECONDS = 60;
    private static final String GENERIC_VERIFICATION_RESPONSE =
            "If your account requires verification, a verification email will be sent.";

    private final UserRepository userRepository;
    private final VerificationTokenRepository verificationTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final EmailService emailService;
    private final RefreshTokenService refreshTokenService;

    // Register a new user
    @Transactional
    public String register(RegisterRequest request) {

        String email = normalizeEmail(request.getEmail());

        if (userRepository.existsByEmail(email)) {
            throw new IllegalArgumentException(
                    "Email is already registered."
            );
        }

        AccountManagementService.validatePasswordLength(request.getPassword());

        User user = User.builder()
                .email(email)
                .password(passwordEncoder.encode(request.getPassword()))
                .enabled(false)
                .build();

        userRepository.save(user);

        String token = UUID.randomUUID().toString();

        VerificationToken verificationToken = new VerificationToken();

        verificationToken.setToken(token);
        verificationToken.setUser(user);
        verificationToken.setExpiryDate(
                LocalDateTime.now()
                        .plusHours(VERIFICATION_EXPIRY_HOURS)
        );

        verificationTokenRepository.save(verificationToken);

        emailService.sendVerificationEmail(
                user.getEmail(),
                token
        );

        log.info("Verification email sent to user ID: {}", user.getId());

        return "Registration successful. Please verify your email.";
    }

    @Transactional
    public String resendVerificationEmail(ResendVerificationRequest request) {
        String email = normalizeEmail(request.getEmail());
        User user = userRepository.findByEmailForUpdate(email).orElse(null);
        if (user == null || user.isEnabled()) {
            return GENERIC_VERIFICATION_RESPONSE;
        }

        LocalDateTime now = LocalDateTime.now();
        VerificationToken previousToken = verificationTokenRepository.findByUserId(user.getId())
                .orElse(null);
        if (previousToken != null) {
            LocalDateTime createdAt = previousToken.getCreatedAt();
            if (createdAt != null && createdAt.plusSeconds(RESEND_COOLDOWN_SECONDS).isAfter(now)) {
                return GENERIC_VERIFICATION_RESPONSE;
            }

            verificationTokenRepository.delete(previousToken);
            verificationTokenRepository.flush();
        }

        String token = UUID.randomUUID().toString();
        VerificationToken verificationToken = new VerificationToken();
        verificationToken.setToken(token);
        verificationToken.setUser(user);
        verificationToken.setExpiryDate(now.plusHours(VERIFICATION_EXPIRY_HOURS));
        verificationTokenRepository.save(verificationToken);

        try {
            emailService.sendVerificationEmail(user.getEmail(), token);
            log.info("Verification email resent to user ID: {}", user.getId());
        } catch (IllegalStateException e) {
            // Retain the previous verification link when delivery fails.
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        }
        return GENERIC_VERIFICATION_RESPONSE;
    }

    // Authenticate user and generate JWT
    @Transactional
    public LoginResult login(LoginRequest request) {

        String email = normalizeEmail(request.getEmail());

        var lockedUser = userRepository.findByEmailForUpdate(email);
        if (lockedUser.isPresent() && lockedUser.get().getPassword() == null) {
            throw new BadCredentialsException("Invalid email or password");
        }
        authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(
                email, request.getPassword()
        ));
        User user = lockedUser.orElseThrow(() -> new BadCredentialsException("Invalid email or password"));

        String accessToken =
                jwtService.generateToken(user.getEmail(), user.getSessionVersion());

        String refreshToken =
                refreshTokenService.createRefreshToken(user);

        log.info("User ID: {} logged in successfully.",
                user.getId());

        return new LoginResult(
                accessToken,
                refreshToken
        );
    }

    // Get currently authenticated user
    public User getCurrentUser() {

        Authentication authentication = SecurityContextHolder
                .getContext()
                .getAuthentication();

        if (authentication == null ||
                !authentication.isAuthenticated()) {

            throw new IllegalStateException(
                    "User is not authenticated."
            );
        }

        String email = authentication.getName();

        return userRepository.findByEmail(email)
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Authenticated user not found."
                        ));
    }

    // Verify email address
    @Transactional
    public void verifyEmail(String token) {

        User user = verificationTokenRepository.findUserIdByToken(token)
                .flatMap(userRepository::findByIdForUpdate)
                .orElseThrow(() -> new IllegalArgumentException("Invalid verification token."));
        VerificationToken verificationToken =
                verificationTokenRepository.findByToken(token)
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        "Invalid verification token."
                                ));

        if (!verificationToken.getExpiryDate()
                .isAfter(LocalDateTime.now())) {

            throw new IllegalStateException(
                    "Verification link has expired."
            );
        }


        if (!user.isEnabled()) {

            user.setEnabled(true);

            userRepository.save(user);
        }

        verificationTokenRepository.delete(verificationToken);

        log.info("User ID: {} verified successfully.", user.getId());
    }

    // Normalize email before registration and login
    static String normalizeEmail(String email) {

        return email.trim().toLowerCase(Locale.ROOT);
    }

    public LoginResult refresh(String refreshToken) {

        RefreshTokenService.RotatedToken rotatedToken =
                refreshTokenService.rotateRefreshToken(refreshToken);

        String accessToken =
                jwtService.generateToken(rotatedToken.email(), rotatedToken.sessionVersion());

        return new LoginResult(
                accessToken,
                rotatedToken.refreshToken()
        );
    }

    public void logout(String refreshToken) {

        if (refreshToken != null && !refreshToken.isBlank()) {

            refreshTokenService.revokeRefreshToken(refreshToken);
        }
    }
}
