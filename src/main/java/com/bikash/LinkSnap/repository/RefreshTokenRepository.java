package com.bikash.LinkSnap.repository;

import com.bikash.LinkSnap.entity.RefreshToken;
import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;

@Repository
public interface RefreshTokenRepository
        extends JpaRepository<RefreshToken, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    @Query("SELECT token.user.id FROM RefreshToken token WHERE token.tokenHash = :tokenHash")
    Optional<Long> findUserIdByTokenHash(String tokenHash);

    @Modifying
    @Query("""
            UPDATE RefreshToken r
            SET r.revoked = true
            WHERE r.familyId = :familyId
            """)
    void revokeTokenFamily(@Param("familyId") String familyId);

    @Modifying
    @Query("""
            UPDATE RefreshToken r
            SET r.revoked = true
            WHERE r.user.id = :userId
            """)
    void revokeAllUserTokens(@Param("userId") Long userId);

    @Transactional
    @Modifying
    @Query("DELETE FROM RefreshToken token WHERE token.expiryDate <= :cutoff")
    int deleteExpired(Instant cutoff);
}
