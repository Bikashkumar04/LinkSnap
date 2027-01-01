package com.bikash.LinkSnap.services;

import com.bikash.LinkSnap.dto.ClickEventResponse;
import com.bikash.LinkSnap.dto.DashboardStatsResponse;
import com.bikash.LinkSnap.dto.ExpiryType;
import com.bikash.LinkSnap.dto.LinkResponse;
import com.bikash.LinkSnap.dto.QrCodeResponse;
import com.bikash.LinkSnap.dto.TopLinkResponse;
import com.bikash.LinkSnap.dto.UpdateUrlRequest;
import com.bikash.LinkSnap.dto.UrlAnalyticsResponse;
import com.bikash.LinkSnap.dto.UrlMappingDto;
import com.bikash.LinkSnap.entity.UrlMapping;
import com.bikash.LinkSnap.repository.ClickEventRepository;
import com.bikash.LinkSnap.repository.LinkWriteRepository;
import com.bikash.LinkSnap.repository.UrlMappingRepository;
import com.bikash.LinkSnap.security.AuthenticationService;
import com.bikash.LinkSnap.util.Base62Encoder;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class UrlMappingService {

    private static final int MAX_GENERATED_CODE_ATTEMPTS = 32;
    private static final Set<String> RESERVED_CODES = Set.of("actuator", "error");

    private final UrlMappingRepository links;
    private final LinkWriteRepository linkWrites;
    private final ClickEventRepository clicks;
    private final AuthenticationService authenticationService;
    private final QRCodeService qrCodeService;

    @Value("${backend.url}")
    private String backendUrl;

    @Transactional
    public UrlMappingDto shortenUrl(UrlMappingDto request) {
        long ownerId = currentUserId();
        String destination = validateDestination(request.getOriginalUrl()).toString();
        String alias = validateAlias(request.getCustomAlias());
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime expiresAt = calculateExpiry(request.getExpiryType(), request.getCustomExpiryAt(), now);

        // An alias may already occupy an automatically generated code. Advance the sequence and try again.
        for (int attempt = 0; attempt < MAX_GENERATED_CODE_ATTEMPTS; attempt++) {
            long id = linkWrites.nextLinkId();
            String code = alias == null ? Base62Encoder.encode(id) : alias;
            if (RESERVED_CODES.contains(code)) {
                continue;
            }
            if (linkWrites.insert(id, ownerId, destination, code, request.getExpiryType(), expiresAt, now)) {
                UrlMappingDto response = new UrlMappingDto();
                response.setOriginalUrl(destination);
                response.setCustomAlias(request.getCustomAlias());
                response.setExpiryType(request.getExpiryType());
                response.setCustomExpiryAt(expiresAt);
                response.setShortCode(code);
                response.setShortUrl(shortUrl(code));
                return response;
            }
            if (alias != null) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Alias already exists");
            }
        }
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Unable to allocate a short code");
    }

    @Transactional
    public URI recordRedirect(String shortCode, String ipAddress, String userAgent) {
        LocalDateTime now = LocalDateTime.now();
        String destination = linkWrites.recordClick(shortCode, now, fitColumn(ipAddress), fitColumn(userAgent))
                .orElseThrow(() -> links.existsByShortCode(shortCode)
                        ? new ResponseStatusException(HttpStatus.GONE, "Link expired")
                        : linkNotFound());
        // A previously stored invalid destination rolls back the count and event.
        return validateDestination(destination);
    }

    public Slice<LinkResponse> getMyLinks(int page, int size) {
        return links.findOwnedLinks(currentUserId(), pageRequest(page, size));
    }

    public LinkResponse getLink(Long id) {
        return toLinkResponse(requireOwnedLink(id));
    }

    @Transactional
    public void deleteLink(Long id) {
        links.delete(requireOwnedLinkForUpdate(id));
    }

    @Transactional
    public LinkResponse updateLink(Long id, UpdateUrlRequest request) {
        UrlMapping link = requireOwnedLinkForUpdate(id);
        if (request.getOriginalUrl() != null) {
            link.setOriginalUrl(validateDestination(request.getOriginalUrl()).toString());
        }
        if (request.getExpiryType() != null) {
            LocalDateTime now = LocalDateTime.now();
            link.setExpiresAt(calculateExpiry(request.getExpiryType(), request.getCustomExpiryAt(), now));
            link.setExpiryType(request.getExpiryType());
        } else if (request.getCustomExpiryAt() != null) {
            throw new IllegalArgumentException("Select CUSTOM to set a custom expiry date.");
        }
        return toLinkResponse(link);
    }

    public UrlAnalyticsResponse getAnalytics(Long id) {
        UrlMapping link = requireOwnedLink(id);
        LocalDateTime expiry = link.getExpiresAt();
        return UrlAnalyticsResponse.builder()
                .originalUrl(link.getOriginalUrl())
                .shortCode(link.getShortCode())
                .clickCount(link.getClickCount())
                .createdAt(link.getCreatedAt())
                .expiryType(link.getExpiryType())
                .expiresAt(expiry)
                .expired(expiry != null && !expiry.isAfter(LocalDateTime.now()))
                .build();
    }

    public DashboardStatsResponse getDashboardStats() {
        return links.summarizeOwnedLinks(currentUserId(), LocalDateTime.now());
    }

    public List<TopLinkResponse> getTopLinks() {
        return links.findTopLinks(currentUserId(), PageRequest.of(0, 5));
    }

    public Slice<ClickEventResponse> getClickHistory(Long id, int page, int size) {
        if (!links.existsByIdAndUserIdAndShortCodeIsNotNull(id, currentUserId())) {
            throw linkNotFound();
        }
        return clicks.findHistory(id, pageRequest(page, size));
    }

    public byte[] generateQrCode(Long id) {
        return qrCodeService.generateQRCode(shortUrl(requireOwnedLink(id).getShortCode()));
    }

    public QrCodeResponse getQrInfo(Long id) {
        UrlMapping link = requireOwnedLink(id);
        return QrCodeResponse.builder()
                .originalUrl(link.getOriginalUrl())
                .shortCode(link.getShortCode())
                .shortUrl(shortUrl(link.getShortCode()))
                .clickCount(link.getClickCount())
                .build();
    }

    private UrlMapping requireOwnedLink(Long id) {
        return links.findByIdAndUserIdAndShortCodeIsNotNull(id, currentUserId())
                .orElseThrow(UrlMappingService::linkNotFound);
    }

    private UrlMapping requireOwnedLinkForUpdate(Long id) {
        return links.findOwnedLinkForUpdate(id, currentUserId())
                .orElseThrow(UrlMappingService::linkNotFound);
    }

    private long currentUserId() {
        return authenticationService.getCurrentUser().getId();
    }

    private String shortUrl(String code) {
        return UriComponentsBuilder.fromUriString(backendUrl).pathSegment(code).build().encode().toUriString();
    }

    private static LinkResponse toLinkResponse(UrlMapping link) {
        return new LinkResponse(link.getId(), link.getOriginalUrl(), link.getShortCode(), link.getClickCount(),
                link.getCreatedAt(), link.getExpiryType(), link.getExpiresAt());
    }

    private static PageRequest pageRequest(int page, int size) {
        if (page < 0 || size < 1 || size > 100 || (long) page * size > 100_000) {
            throw new IllegalArgumentException("Use a non-negative page, a size from 1 to 100, and an offset up to 100000.");
        }
        return PageRequest.of(page, size);
    }

    private static URI validateDestination(String destination) {
        if (destination != null && destination.length() <= 2048) {
            try {
                URI uri = new URI(destination);
                if (("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme()))
                        && uri.getHost() != null && uri.getUserInfo() == null) {
                    return uri;
                }
            } catch (URISyntaxException ignored) {
                // Return a validation message without echoing the supplied destination.
            }
        }
        throw new IllegalArgumentException("Destination must be an absolute HTTP or HTTPS URL of at most 2048 characters.");
    }

    private static String validateAlias(String alias) {
        if (alias == null || alias.isBlank()) {
            return null;
        }
        if (RESERVED_CODES.contains(alias)) {
            throw new IllegalArgumentException("This alias is reserved.");
        }
        if (!alias.matches("[A-Za-z0-9_.-]{1,255}") || ".".equals(alias) || "..".equals(alias)) {
            throw new IllegalArgumentException("Use 1 to 255 letters, digits, dots, hyphens, or underscores for an alias.");
        }
        return alias;
    }

    private static LocalDateTime calculateExpiry(ExpiryType type, LocalDateTime custom, LocalDateTime now) {
        if (type == ExpiryType.CUSTOM && (custom == null || !custom.isAfter(now))) {
            throw new IllegalArgumentException("Custom expiry must be in the future.");
        }
        if (type == null || type == ExpiryType.LIFETIME) {
            return null;
        }
        return switch (type) {
            case ONE_HOUR -> now.plusHours(1);
            case ONE_DAY -> now.plusDays(1);
            case ONE_WEEK -> now.plusWeeks(1);
            case ONE_MONTH -> now.plusMonths(1);
            case CUSTOM -> custom;
            case EXPIRED_NOW -> now.minusSeconds(1);
            case LIFETIME -> null;
        };
    }

    private static String fitColumn(String value) {
        if (value == null || value.length() <= 255) {
            return value;
        }
        int end = Character.isHighSurrogate(value.charAt(254)) ? 254 : 255;
        return value.substring(0, end);
    }

    private static ResponseStatusException linkNotFound() {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "Link not found");
    }
}
