package com.spiceroute.feedback.menu;

import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Tag(name = "Menu", description = "Database-backed menu item images")
@RestController
public class MenuItemImageController {
    private final MenuItemImageService service;

    public MenuItemImageController(MenuItemImageService service) {
        this.service = service;
    }

    @PostMapping(value = "/api/menu/items/{id}/image", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
    public ResponseEntity<Void> upload(@PathVariable UUID id, @RequestPart("file") MultipartFile file) {
        service.upload(id, file);
        return ResponseEntity.noContent().build();
    }

    @DeleteMapping("/api/menu/items/{id}/image")
    @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
    public ResponseEntity<Void> remove(@PathVariable UUID id) {
        service.remove(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/menu/items/{id}/image")
    @PreAuthorize("hasAnyRole('OWNER','MANAGER')")
    public ResponseEntity<byte[]> getForOwner(@PathVariable UUID id) {
        return response(service.getForOwner(id));
    }

    @GetMapping("/api/public/menu-items/{id}/image")
    public ResponseEntity<byte[]> getPublic(@PathVariable UUID id) {
        return response(service.getPublic(id));
    }

    private ResponseEntity<byte[]> response(MenuItemImageService.ImageData image) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(image.mimeType()))
                .contentLength(image.bytes().length)
                .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS).cachePublic())
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .header("X-Content-Type-Options", "nosniff")
                .body(image.bytes());
    }
}