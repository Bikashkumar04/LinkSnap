package com.bikash.LinkSnap.security;

import com.bikash.LinkSnap.repository.PasswordResetTokenRepository;
import com.bikash.LinkSnap.repository.RefreshTokenRepository;
import com.bikash.LinkSnap.repository.VerificationTokenRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

@Slf4j
@Service
@RequiredArgsConstructor
public class ExpiredTokenCleanup {

    private final RefreshTokenRepository refreshTokens;
    private final PasswordResetTokenRepository resetTokens;
    private final VerificationTokenRepository verificationTokens;

    @Scheduled(cron = "${app.auth.cleanup-cron:0 15 * * * *}", zone = "UTC")
    public void deleteExpiredTokens() {
        Instant cutoff = Instant.now();

        // Rotated tokens share the original expiry. Keep revoked rows until their family expires.
        int refresh = refreshTokens.deleteExpired(cutoff);
        int reset = resetTokens.deleteExpired(cutoff);
        // Verification timestamps are stored as local date-times by the registration flow.
        int verification = verificationTokens.deleteExpired(
                LocalDateTime.ofInstant(cutoff, ZoneId.systemDefault())
        );

        if (refresh + reset + verification > 0) {
            log.info("Deleted expired tokens: refresh={}, reset={}, verification={}",
                    refresh, reset, verification);
        }
    }
}
