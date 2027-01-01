package com.bikash.LinkSnap.repository;

import com.bikash.LinkSnap.entity.VerificationToken;
import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
public interface VerificationTokenRepository
        extends JpaRepository<VerificationToken, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<VerificationToken> findByToken(String token);

    @Query("SELECT token.user.id FROM VerificationToken token WHERE token.token = :value")
    Optional<Long> findUserIdByToken(String value);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<VerificationToken> findByUserId(Long userId);

    @Transactional
    @Modifying
    @Query("DELETE FROM VerificationToken token WHERE token.expiryDate <= :cutoff")
    int deleteExpired(LocalDateTime cutoff);
}
