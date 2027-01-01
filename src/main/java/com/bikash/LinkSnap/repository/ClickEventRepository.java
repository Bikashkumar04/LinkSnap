package com.bikash.LinkSnap.repository;

import com.bikash.LinkSnap.dto.ClickEventResponse;
import com.bikash.LinkSnap.entity.ClickEvent;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ClickEventRepository extends JpaRepository<ClickEvent, Long> {

    @Query("""
            SELECT new com.bikash.LinkSnap.dto.ClickEventResponse(e.clickTime, e.ipAddress, e.userAgent)
            FROM ClickEvent e
            WHERE e.urlMapping.id = :linkId
            ORDER BY e.clickTime DESC, e.id DESC
            """)
    Slice<ClickEventResponse> findHistory(Long linkId, Pageable page);
}
