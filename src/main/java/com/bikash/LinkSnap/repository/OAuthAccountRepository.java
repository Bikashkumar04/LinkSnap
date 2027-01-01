package com.bikash.LinkSnap.repository;

import com.bikash.LinkSnap.entity.OAuthAccount;
import com.bikash.LinkSnap.entity.OAuthAccount.Provider;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface OAuthAccountRepository extends JpaRepository<OAuthAccount, UUID> {

    Optional<OAuthAccount> findByProviderAndProviderUserId(Provider provider, String providerUserId);

    boolean existsByUserIdAndProvider(Long userId, Provider provider);
}
