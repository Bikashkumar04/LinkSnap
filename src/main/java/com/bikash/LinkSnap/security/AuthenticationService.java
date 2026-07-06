package com.bikash.LinkSnap.security;

import com.bikash.LinkSnap.dto.AuthResponse;
import com.bikash.LinkSnap.dto.LoginRequest;
import com.bikash.LinkSnap.dto.RegisterRequest;
import com.bikash.LinkSnap.entity.User;
import com.bikash.LinkSnap.entity.VerificationToken;
import com.bikash.LinkSnap.repository.UserRepository;
import com.bikash.LinkSnap.repository.VerificationTokenRepository;
import com.bikash.LinkSnap.services.EmailService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthenticationService {

    private static final int VERIFICATION_EXPIRY_HOURS = 24;

    private final UserRepository userRepository;
    private final VerificationTokenRepository verificationTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final AuthenticationManager authenticationManager;
    private final JwtService jwtService;
    private final EmailService emailService;

    /**
     * Registers a new user and sends a verification email.
     */
    @Transactional
    public void register(RegisterRequest request) {

        log.info("Registering user with email: {}", request.getEmail());

        if (userRepository.existsByEmail(request.getEmail())) {
            throw new IllegalArgumentException("Email is already registered.");
        }

        if (userRepository.existsByUsername(request.getUsername())) {
            throw new IllegalArgumentException("Username is already taken.");
        }


        User user = User.builder()
                .username(request.getUsername())
                .email(request.getEmail())
                .password(passwordEncoder.encode(request.getPassword()))
                .role("USER")
                .enabled(false)
                .build();

        userRepository.save(user);

        String token = UUID.randomUUID().toString();

        VerificationToken verificationToken = new VerificationToken();
        verificationToken.setToken(token);
        verificationToken.setUser(user);
        verificationToken.setExpiryDate(
                LocalDateTime.now().plusHours(VERIFICATION_EXPIRY_HOURS)
        );

        verificationTokenRepository.save(verificationToken);

        emailService.sendVerificationEmail(
                user.getUsername(),
                user.getEmail(),
                token
        );

        log.info("Verification email sent to {}", user.getEmail());
    }

    /**
     * Authenticates a user and returns a JWT token.
     */
    public AuthResponse login(LoginRequest request) {

        User user = userRepository
                .findByEmailOrUsername(
                        request.getIdentifier(),
                        request.getIdentifier()
                )
                .orElseThrow(() ->
                        new BadCredentialsException(
                                "Invalid email/username or password."
                        ));

        if (!user.isEnabled()) {
            throw new IllegalStateException(
                    "Please verify your email before logging in."
            );
        }

        authenticationManager.authenticate(
                new UsernamePasswordAuthenticationToken(
                        request.getIdentifier(),
                        request.getPassword()
                )
        );

        String jwtToken = jwtService.generateToken(user.getEmail());

        log.info("User {} logged in successfully.", user.getEmail());

        return new AuthResponse(jwtToken);
    }

    /**
     * Returns the currently authenticated user.
     */
    public User getCurrentUser() {

        String username = SecurityContextHolder
                .getContext()
                .getAuthentication()
                .getName();

        return userRepository
                .findByEmailOrUsername(username, username)
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Authenticated user not found."
                        ));
    }

    /**
     * Verifies a user's email address using the verification token.
     */
    @Transactional
    public void verifyEmail(String token) {

        VerificationToken verificationToken =
                verificationTokenRepository
                        .findByToken(token)
                        .orElseThrow(() ->
                                new IllegalArgumentException(
                                        "Invalid verification token."
                                ));

        if (verificationToken.getExpiryDate()
                .isBefore(LocalDateTime.now())) {

            verificationTokenRepository.delete(verificationToken);

            throw new IllegalStateException(
                    "Verification link has expired."
            );
        }

        User user = verificationToken.getUser();

        if (user.isEnabled()) {
            verificationTokenRepository.delete(verificationToken);
            return;
        }

        user.setEnabled(true);

        userRepository.save(user);

        verificationTokenRepository.delete(verificationToken);

        log.info("User {} verified successfully.", user.getEmail());
    }
}