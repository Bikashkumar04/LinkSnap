package com.bikash.LinkSnap.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtParser;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.MalformedJwtException;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.time.Instant;
import java.util.Date;

@Service
public class JwtService {

    private final SecretKey signingKey;
    private final JwtParser parser;
    private final long expirationMillis;

    public JwtService(
            @Value("${security.jwt.secret-key}") String secretKey,
            @Value("${security.jwt.expiration-time}") long expirationMillis
    ) {
        this.signingKey = Keys.hmacShaKeyFor(Decoders.BASE64.decode(secretKey));
        this.expirationMillis = expirationMillis;
        this.parser = Jwts.parser()
                .verifyWith(signingKey)
                .sig().clear().add(Jwts.SIG.HS256).and()
                .build();
    }

    public String generateToken(String email, long sessionVersion) {
        Instant now = Instant.now();
        return Jwts.builder()
                .subject(email)
                .claim("sessionVersion", sessionVersion)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusMillis(expirationMillis)))
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact();
    }

    AccessToken parseAccessToken(String token) {
        Claims claims = parser.parseSignedClaims(token).getPayload();
        String email = claims.getSubject();
        if (email == null || email.isBlank() || claims.getExpiration() == null) {
            throw new MalformedJwtException("Access token is missing required claims");
        }

        Long version = claims.get("sessionVersion", Long.class);
        // Access tokens issued before session versioning belong to version zero.
        return new AccessToken(email, version == null ? 0 : version);
    }

    record AccessToken(String email, long sessionVersion) {}
}
