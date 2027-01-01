package com.bikash.LinkSnap.repository;

import com.bikash.LinkSnap.entity.PasswordResetToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, UUID> {

    Optional<PasswordResetToken> findByUserId(Long userId);

    @Query("SELECT token.userId FROM PasswordResetToken token WHERE token.tokenHash = :tokenHash")
    Optional<Long> findUserIdByTokenHash(String tokenHash);
}
