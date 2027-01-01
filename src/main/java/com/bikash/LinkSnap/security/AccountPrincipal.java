package com.bikash.LinkSnap.security;

import com.bikash.LinkSnap.repository.UserRepository.AccountCredentials;

import java.util.List;

final class AccountPrincipal extends org.springframework.security.core.userdetails.User {

    private final long sessionVersion;

    AccountPrincipal(AccountCredentials account) {
        super(account.email(), account.password() == null ? "" : account.password(),
                account.enabled(), true, true, true, List.of());
        sessionVersion = account.sessionVersion();
    }

    long sessionVersion() {
        return sessionVersion;
    }
}
