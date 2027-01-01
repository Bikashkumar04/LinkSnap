package com.bikash.LinkSnap.repository;

import com.bikash.LinkSnap.entity.VerificationToken;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface VerificationTokenRepository
        extends JpaRepository<VerificationToken, Long> {

    Optional<VerificationToken> findByToken(String token);

    @Query("SELECT token.user.id FROM VerificationToken token WHERE token.token = :value")
    Optional<Long> findUserIdByToken(String value);

    Optional<VerificationToken> findByUserId(Long userId);

    void deleteByUserId(Long userId);
}
