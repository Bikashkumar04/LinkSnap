package com.bikash.LinkSnap.repository;

import com.bikash.LinkSnap.dto.ExpiryType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class LinkWriteRepository {

    private final JdbcClient jdbc;

    public long nextLinkId() {
        return jdbc.sql("SELECT nextval(pg_get_serial_sequence('url_mappings', 'id'))")
                .query(Long.class).single();
    }

    public boolean insert(long id, long ownerId, String destination, String shortCode,
                          ExpiryType expiryType, LocalDateTime expiresAt, LocalDateTime now) {
        return jdbc.sql("""
                INSERT INTO url_mappings (id, user_id, original_url, short_code, expiry_type, expires_at, created_at)
                VALUES (:id, :ownerId, :destination, :shortCode, :expiryType, :expiresAt, :now)
                ON CONFLICT (short_code) DO NOTHING
                """)
                .param("id", id)
                .param("ownerId", ownerId)
                .param("destination", destination)
                .param("shortCode", shortCode)
                .param("expiryType", expiryType == null ? null : expiryType.name())
                .param("expiresAt", expiresAt)
                .param("now", now)
                .update() == 1;
    }

    public Optional<String> recordClick(String shortCode, LocalDateTime now, String ipAddress, String userAgent) {
        // PostgreSQL updates the row under a lock and records the matching event in the same statement.
        return jdbc.sql("""
                WITH clicked AS (
                    UPDATE url_mappings
                    SET click_count = click_count + 1
                    WHERE short_code = :shortCode AND (expires_at IS NULL OR expires_at > :now)
                    RETURNING id, original_url
                ), event AS (
                    INSERT INTO click_event (url_mapping_id, click_time, ip_address, user_agent)
                    SELECT id, :now, :ipAddress, :userAgent FROM clicked
                )
                SELECT original_url FROM clicked
                """)
                .param("shortCode", shortCode)
                .param("now", now)
                .param("ipAddress", ipAddress)
                .param("userAgent", userAgent)
                .query(String.class).optional();
    }
}
