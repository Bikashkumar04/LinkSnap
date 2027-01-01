package com.bikash.LinkSnap.dto;

import lombok.Data;
import lombok.AllArgsConstructor;

import java.time.LocalDateTime;

@Data
@AllArgsConstructor
public class LinkResponse {

    private Long id;
    private String originalUrl;
    private String shortCode;
    private Long clickCount;
    private LocalDateTime createdAt;
    private ExpiryType expiryType;
    private LocalDateTime expiresAt;
}
