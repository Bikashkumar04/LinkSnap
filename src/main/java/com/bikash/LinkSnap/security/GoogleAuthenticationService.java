package com.bikash.LinkSnap.security;

import com.bikash.LinkSnap.dto.RegisterRequest;
import com.bikash.LinkSnap.entity.OAuthAccount;
import com.bikash.LinkSnap.entity.User;
import com.bikash.LinkSnap.repository.OAuthAccountRepository;
import com.bikash.LinkSnap.repository.UserRepository;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.bikash.LinkSnap.entity.OAuthAccount.Provider.GOOGLE;

@Service
@RequiredArgsConstructor
public class GoogleAuthenticationService {

    private final UserRepository users;
    private final OAuthAccountRepository accounts;
    private final RefreshTokenService refreshTokens;
    private final Validator validator;

    GoogleIdentity readIdentity(OidcIdToken token) {
        String subject = token.getSubject();
        String email = token.getEmail();
        if (subject == null || subject.isBlank() || subject.length() > 255
                || email == null || !Boolean.TRUE.equals(token.getEmailVerified())) {
            throw new BadCredentialsException("A verified Google email is required.");
        }

        String normalizedEmail = AuthenticationService.normalizeEmail(email);
        if (!validator.validateValue(RegisterRequest.class, "email", normalizedEmail).isEmpty()) {
            throw new BadCredentialsException("The Google email is invalid.");
        }
        return new GoogleIdentity(subject, normalizedEmail);
    }

    @Transactional
    public SignInResult signIn(GoogleIdentity identity) {
        var linked = accounts.findByProviderAndProviderUserId(GOOGLE, identity.subject());
        if (linked.isPresent()) {
            User user = users.findByIdForUpdate(linked.get().getUserId())
                    .filter(User::isEnabled)
                    .orElseThrow(() -> new BadCredentialsException("Google sign-in is unavailable."));
            return new SignInResult(refreshTokens.createRefreshToken(user));
        }

        var matchingAccount = users.findByEmailForUpdate(identity.email());
        if (matchingAccount.isPresent()) {
            User user = matchingAccount.get();
            if (!user.isEnabled() || user.getPassword() == null) {
                throw new BadCredentialsException("Google sign-in is unavailable.");
            }
            return new SignInResult(null);
        }

        User user = users.save(User.builder().email(identity.email()).enabled(true).build());
        accounts.saveAndFlush(new OAuthAccount(user.getId(), GOOGLE, identity.subject()));
        return new SignInResult(refreshTokens.createRefreshToken(user));
    }

    @Transactional
    public void link(GoogleIdentity identity, String email, long sessionVersion) {
        User user = users.findByEmailForUpdate(email)
                .filter(User::isEnabled)
                .filter(account -> account.getSessionVersion() == sessionVersion)
                .filter(account -> account.getPassword() != null)
                .filter(account -> account.getEmail().equals(identity.email()))
                .orElseThrow(() -> new IllegalArgumentException(
                        "Sign in to the matching LinkSnap account to link Google."
                ));

        var linked = accounts.findByProviderAndProviderUserId(GOOGLE, identity.subject());
        if (linked.isPresent() && linked.get().getUserId().equals(user.getId())) {
            return;
        }
        if (linked.isPresent() || accounts.existsByUserIdAndProvider(user.getId(), GOOGLE)) {
            throw new IllegalArgumentException("This Google account cannot be linked.");
        }

        accounts.saveAndFlush(new OAuthAccount(user.getId(), GOOGLE, identity.subject()));
    }

    record GoogleIdentity(String subject, String email) {}

    record SignInResult(String refreshToken) {}
}
