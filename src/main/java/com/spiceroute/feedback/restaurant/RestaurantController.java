package com.spiceroute.feedback.restaurant;

import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.Arrays;
import java.util.concurrent.TimeUnit;

@Tag(name = "Restaurant", description = "Owner's restaurant settings")
@RestController
@RequestMapping("/api/restaurants")
public class RestaurantController {

    private final RestaurantService service;

    public RestaurantController(RestaurantService service) {
        this.service = service;
    }

    /** B6.4 */
    @GetMapping("/me")
    @PreAuthorize("hasRole('OWNER')")
    public RestaurantResponse getMyRestaurant() {
        return service.getMyRestaurant();
    }

    /** B6.5 */
    @PutMapping("/me")
    @PreAuthorize("hasRole('OWNER')")
    public RestaurantResponse updateMyRestaurant(@Valid @RequestBody UpdateRestaurantRequest req) {
        return service.updateMyRestaurant(req);
    }

    /** Upload a logo image for the owner's restaurant. */
    @PostMapping(value = "/me/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasRole('OWNER')")
    public RestaurantResponse uploadLogo(@RequestPart("file") MultipartFile file) {
        return service.uploadLogo(file);
    }

    /** Remove the uploaded logo image for the owner's restaurant. */
    @DeleteMapping("/me/logo")
    @PreAuthorize("hasRole('OWNER')")
    public RestaurantResponse removeLogo() {
        return service.removeLogo();
    }

    /** Retrieve logo image for the owner's restaurant (authenticated). */
    @GetMapping("/me/logo")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<ByteArrayResource> getMyLogo() {
        RestaurantService.LogoData logo = service.getMyLogo();
        return buildLogoResponse(logo);
    }

    /** Retrieve logo image for a restaurant by slug (public access for customer-facing pages). */
    @GetMapping("/{slug}/logo")
    public ResponseEntity<ByteArrayResource> getLogoBySlug(@PathVariable String slug) {
        RestaurantService.LogoData logo = service.getLogoBySlug(slug);
        return buildLogoResponse(logo);
    }

    private ResponseEntity<ByteArrayResource> buildLogoResponse(RestaurantService.LogoData logo) {
        ByteArrayResource resource = new ByteArrayResource(logo.image()) {
            @Override
            public String getFilename() {
                return logo.filename() != null ? logo.filename() : "logo";
            }
        };

        MediaType mediaType = MediaType.parseMediaType(logo.mimeType());

        // Cache for 1 hour with ETag based on content hash
        String etag = "\"" + Integer.toHexString(Arrays.hashCode(logo.image())) + "\"";

        return ResponseEntity.ok()
                .contentType(mediaType)
                .contentLength(logo.image().length)
                .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePublic())
                .eTag(etag)
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline; filename=\"" + resource.getFilename() + "\"")
                .body(resource);
    }
}
