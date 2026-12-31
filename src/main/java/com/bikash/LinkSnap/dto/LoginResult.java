package com.bikash.LinkSnap.dto;

public record LoginResult(
        String accessToken,
        String refreshToken
) {
}