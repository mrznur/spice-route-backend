package com.spiceroute.feedback.auth;

import com.spiceroute.feedback.common.ApiException;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.concurrent.TimeUnit;

@RestController
@RequestMapping("/api/users/me")
public class UserProfileController {
    private final UserProfileService service;

    public UserProfileController(UserProfileService service) {
        this.service = service;
    }

    @GetMapping
    public UserProfileResponse getProfile() {
        return service.getProfile();
    }

    @PutMapping
    public UserProfileResponse updateProfile(@Valid @RequestBody UpdateUserProfileRequest request) {
        return service.updateProfile(request);
    }

    @PutMapping("/notifications")
    public UserProfileResponse updateNotifications(@RequestBody NotificationPreferencesRequest request) {
        return service.updateNotifications(request);
    }

    @PostMapping(value = "/avatar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void uploadAvatar(@RequestPart("file") MultipartFile file) {
        service.uploadAvatar(file);
    }

    @DeleteMapping("/avatar")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeAvatar() {
        service.removeAvatar();
    }

    @GetMapping("/avatar")
    public ResponseEntity<byte[]> getAvatar() {
        UserProfileService.AvatarData avatar = service.getAvatar();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(avatar.mimeType()))
                .contentLength(avatar.bytes().length)
                .cacheControl(CacheControl.noStore().cachePrivate())
                .header(HttpHeaders.CONTENT_DISPOSITION, "inline")
                .header("X-Content-Type-Options", "nosniff")
                .body(avatar.bytes());
    }
}
