package com.bikash.LinkSnap.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.util.Date;

@Service
public class JwtService {

    @Value("${security.jwt.secret-key}")
    private String secretKey;

    @Value("${security.jwt.expiration-time}")
    private long jwtExpiration;

    // Generate signing key
    private SecretKey getSigningKey() {

        byte[] keyBytes = Decoders.BASE64.decode(secretKey);

        return Keys.hmacShaKeyFor(keyBytes);
    }

    // Generate JWT
    public String generateToken(String email, long sessionVersion) {

        Date now = new Date();

        return Jwts.builder()
                .subject(email)
                .claim("sessionVersion", sessionVersion)
                .issuedAt(now)
                .expiration(new Date(
                        now.getTime() + jwtExpiration
                ))
                .signWith(getSigningKey(), Jwts.SIG.HS256)
                .compact();
    }

    // Extract email from JWT
    public String extractEmail(String token) {

        return extractAllClaims(token).getSubject();
    }

    // Parse claims and verify signature
    private Claims extractAllClaims(String token) {

        return Jwts.parser()
                .verifyWith(getSigningKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    // Validate JWT
    public boolean isTokenValid(
            String token,
            UserDetails userDetails) {

        try {

            Claims claims = extractAllClaims(token);

            Long version = claims.get("sessionVersion", Long.class);
            return userDetails instanceof AccountPrincipal account
                    && account.sessionVersion() == (version == null ? 0 : version)
                    && userDetails.isEnabled()
                    && userDetails.getUsername()
                    .equals(claims.getSubject())
                    && claims.getExpiration() != null
                    && claims.getExpiration().after(new Date());

        } catch (JwtException | IllegalArgumentException e) {

            return false;
        }
    }
}
