package com.bikash.LinkSnap.controller;

import com.bikash.LinkSnap.dto.*;
import com.bikash.LinkSnap.services.UrlMappingService;
import lombok.AllArgsConstructor;
import org.springframework.data.domain.Slice;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/url-mapping")
@AllArgsConstructor
public class UrlMappingController {
    private final UrlMappingService urlMappingService;

    @PostMapping("/shorten")
    public ResponseEntity<UrlMappingDto> shortenUrl(@RequestBody UrlMappingDto urlMappingDto) {
        return ResponseEntity.ok(
                urlMappingService.shortenUrl(urlMappingDto)
        );
    }

    @GetMapping("/my-links")
    public ResponseEntity<List<LinkResponse>> getMyLinks(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return pageResponse(urlMappingService.getMyLinks(page, size));
    }

    //Get Single Link
    @GetMapping("/{id}")
    public ResponseEntity<LinkResponse> getLink(
            @PathVariable Long id) {

        return ResponseEntity.ok(
                urlMappingService.getLink(id)
        );
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<String> deleteLink(
            @PathVariable Long id) {

        urlMappingService.deleteLink(id);

        return ResponseEntity.ok(
                "Link deleted successfully"
        );
    }


    @PutMapping("/{id}")
    public ResponseEntity<LinkResponse> updateLink(
            @PathVariable Long id,
            @RequestBody UpdateUrlRequest request) {

        return ResponseEntity.ok(
                urlMappingService.updateLink(
                        id,
                        request
                )
        );
    }


    @GetMapping("/{id}/analytics")
    public ResponseEntity<UrlAnalyticsResponse>
    getAnalytics(
            @PathVariable Long id) {

        return ResponseEntity.ok(
                urlMappingService
                        .getAnalytics(id)
        );
    }

    @GetMapping("/{id}/click-history")
    public ResponseEntity<List<ClickEventResponse>> getClickHistory(
            @PathVariable Long id, @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "50") int size) {
        return pageResponse(urlMappingService.getClickHistory(id, page, size));
    }

    @GetMapping(
            value = "/{id}/qr",
            produces = MediaType.IMAGE_PNG_VALUE
    )
    public ResponseEntity<byte[]>
    generateQrCode(
            @PathVariable Long id) {

        return ResponseEntity.ok(
                urlMappingService
                        .generateQrCode(id)
        );
    }



    @GetMapping("/{id}/qr-info")
    public ResponseEntity<QrCodeResponse>
    getQrInfo(
            @PathVariable Long id) {

        return ResponseEntity.ok(
                urlMappingService.getQrInfo(id)
        );
    }

    private static <T> ResponseEntity<List<T>> pageResponse(Slice<T> slice) {
        return ResponseEntity.ok()
                .header("X-Has-Next-Page", Boolean.toString(slice.hasNext()))
                .body(slice.getContent());
    }
}
