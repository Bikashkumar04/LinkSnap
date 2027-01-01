package com.bikash.LinkSnap.repository;

import com.bikash.LinkSnap.entity.PasswordResetToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<PasswordResetToken> findByUserId(Long userId);

    @Query("SELECT token.userId FROM PasswordResetToken token WHERE token.tokenHash = :tokenHash")
    Optional<Long> findUserIdByTokenHash(String tokenHash);

    @Transactional
    @Modifying
    @Query("DELETE FROM PasswordResetToken token WHERE token.expiresAt <= :cutoff")
    int deleteExpired(Instant cutoff);
}
