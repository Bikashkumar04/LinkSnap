package com.bikash.LinkSnap.repository;

import com.bikash.LinkSnap.dto.DashboardStatsResponse;
import com.bikash.LinkSnap.dto.LinkResponse;
import com.bikash.LinkSnap.dto.TopLinkResponse;
import com.bikash.LinkSnap.entity.UrlMapping;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface UrlMappingRepository extends JpaRepository<UrlMapping, Long> {

    boolean existsByShortCode(String shortCode);

    boolean existsByIdAndUserIdAndShortCodeIsNotNull(Long id, Long userId);

    Optional<UrlMapping> findByIdAndUserIdAndShortCodeIsNotNull(Long id, Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM UrlMapping u WHERE u.id = :id AND u.user.id = :userId AND u.shortCode IS NOT NULL")
    Optional<UrlMapping> findOwnedLinkForUpdate(Long id, Long userId);

    @Query("""
            SELECT new com.bikash.LinkSnap.dto.LinkResponse(
                u.id, u.originalUrl, u.shortCode, u.clickCount, u.createdAt, u.expiryType, u.expiresAt
            )
            FROM UrlMapping u
            WHERE u.user.id = :userId AND u.shortCode IS NOT NULL
            ORDER BY u.id DESC
            """)
    Slice<LinkResponse> findOwnedLinks(Long userId, Pageable page);

    @Query("""
            SELECT new com.bikash.LinkSnap.dto.DashboardStatsResponse(
                count(u), coalesce(sum(u.clickCount), 0L),
                count(u) - coalesce(sum(case when u.expiresAt <= :now then 1L else 0L end), 0L),
                coalesce(sum(case when u.expiresAt <= :now then 1L else 0L end), 0L)
            )
            FROM UrlMapping u WHERE u.user.id = :userId AND u.shortCode IS NOT NULL
            """)
    DashboardStatsResponse summarizeOwnedLinks(Long userId, LocalDateTime now);

    @Query("""
            SELECT new com.bikash.LinkSnap.dto.TopLinkResponse(u.id, u.shortCode, u.originalUrl, u.clickCount)
            FROM UrlMapping u WHERE u.user.id = :userId AND u.shortCode IS NOT NULL
            ORDER BY u.clickCount DESC, u.id DESC
            """)
    List<TopLinkResponse> findTopLinks(Long userId, Pageable limit);
}
