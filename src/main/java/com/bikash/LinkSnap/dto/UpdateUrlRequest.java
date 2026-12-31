package com.bikash.LinkSnap.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class UpdateUrlRequest {
    private String originalUrl;
    private ExpiryType expiryType;
    private LocalDateTime customExpiryAt;
}
