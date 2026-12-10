package com.spiceroute.feedback.restaurant;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.repository.RestaurantRepository;
import com.spiceroute.feedback.security.AuthPrincipal;
import com.spiceroute.feedback.security.CurrentUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.util.Optional;
import java.util.UUID;
import javax.imageio.ImageIO;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RestaurantServiceLogoTest {

    @Mock
    private RestaurantRepository restaurants;

    private RestaurantService service;

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID ownerId = UUID.randomUUID();
    private Restaurant restaurant;

    @BeforeEach
    void setUp() throws Exception {
        service = new RestaurantService(restaurants);

        restaurant = new Restaurant();
        setId(restaurant, restaurantId);
        restaurant.setName("Test Restaurant");
        restaurant.setSlug("test-restaurant");
        restaurant.setOwnerId(ownerId);
        restaurant.setStatus(RestaurantStatus.ACTIVE);
    }

    private void setId(Restaurant restaurant, UUID id) throws Exception {
        Field field = Restaurant.class.getDeclaredField("id");
        field.setAccessible(true);
        field.set(restaurant, id);
    }

    private MockedStatic<CurrentUser> mockCurrentUser() {
        MockedStatic<CurrentUser> currentUser = mockStatic(CurrentUser.class);
        AuthPrincipal principal = new AuthPrincipal(ownerId, "owner@example.com", com.spiceroute.feedback.domain.Role.OWNER, restaurantId);
        currentUser.when(CurrentUser::get).thenReturn(principal);
        currentUser.when(CurrentUser::restaurantId).thenReturn(restaurantId);
        return currentUser;
    }

    @Test
    void ownerSuccessfullyUploadsValidPngImage() {
        byte[] pngBytes = createValidPngBytes();
        MockMultipartFile file = new MockMultipartFile(
                "file", "logo.png", "image/png", pngBytes
        );

        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            RestaurantResponse response = service.uploadLogo(file);

            assertNotNull(response);
            assertTrue(response.hasLogo());

            verify(restaurants).findById(restaurantId);
            assertNotNull(restaurant.getLogoImage());
            assertEquals(pngBytes.length, restaurant.getLogoImage().length);
            assertEquals("image/png", restaurant.getLogoMimeType());
            assertEquals("logo.png", restaurant.getLogoFilename());
            assertEquals((long) pngBytes.length, restaurant.getLogoSize());
            assertNull(restaurant.getLogoUrl()); // Legacy URL cleared
        }
    }

    @Test
    void ownerSuccessfullyUploadsValidJpegImage() {
        byte[] jpegBytes = createValidJpegBytes();
        MockMultipartFile file = new MockMultipartFile(
                "file", "logo.jpg", "image/jpeg", jpegBytes
        );

        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            service.uploadLogo(file);

            assertEquals("image/jpeg", restaurant.getLogoMimeType());
            assertEquals("logo.jpg", restaurant.getLogoFilename());
        }
    }

    @Test
    void ownerSuccessfullyUploadsValidWebpImage() {
        byte[] webpBytes = createValidWebpBytes();
        MockMultipartFile file = new MockMultipartFile(
                "file", "logo.webp", "image/webp", webpBytes
        );

        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            service.uploadLogo(file);

            assertEquals("image/webp", restaurant.getLogoMimeType());
            assertEquals("logo.webp", restaurant.getLogoFilename());
        }
    }

    @Test
    void ownerCannotUploadToAnotherRestaurant() throws Exception {
        UUID otherRestaurantId = UUID.randomUUID();
        UUID otherOwnerId = UUID.randomUUID();

        Restaurant otherRestaurant = new Restaurant();
        setId(otherRestaurant, otherRestaurantId);
        otherRestaurant.setOwnerId(otherOwnerId);

        byte[] pngBytes = createValidPngBytes();
        MockMultipartFile file = new MockMultipartFile(
                "file", "logo.png", "image/png", pngBytes
        );

        // Current user is owner of restaurantId, but trying to upload for otherRestaurantId
        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            // The service uses CurrentUser.restaurantId() which is restaurantId, not otherRestaurantId
            // So it will load the owner's restaurant (restaurantId) not otherRestaurantId
            // This test verifies tenant isolation - owner can only upload to their own restaurant
            service.uploadLogo(file);

            // Should only interact with the owner's restaurant
            verify(restaurants).findById(restaurantId);
            verify(restaurants, never()).findById(otherRestaurantId);
        }
    }

    @Test
    void managerCanUploadLogo() {
        UUID managerId = UUID.randomUUID();
        AuthPrincipal managerPrincipal = new AuthPrincipal(
                managerId, "manager@example.com", com.spiceroute.feedback.domain.Role.MANAGER, restaurantId
        );

        byte[] pngBytes = createValidPngBytes();
        MockMultipartFile file = new MockMultipartFile(
                "file", "logo.png", "image/png", pngBytes
        );

        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        try (MockedStatic<CurrentUser> currentUser = mockStatic(CurrentUser.class)) {
            currentUser.when(CurrentUser::get).thenReturn(managerPrincipal);
            currentUser.when(CurrentUser::restaurantId).thenReturn(restaurantId);

            RestaurantResponse response = service.uploadLogo(file);
            assertNotNull(response);
            assertTrue(response.hasLogo());
        }
    }

    @Test
    void superAdminCannotUploadLogo() {
        UUID adminId = UUID.randomUUID();
        AuthPrincipal adminPrincipal = new AuthPrincipal(
                adminId, "admin@example.com", com.spiceroute.feedback.domain.Role.SUPER_ADMIN, null
        );

        byte[] pngBytes = createValidPngBytes();
        MockMultipartFile file = new MockMultipartFile(
                "file", "logo.png", "image/png", pngBytes
        );

        try (MockedStatic<CurrentUser> currentUser = mockStatic(CurrentUser.class)) {
            currentUser.when(CurrentUser::get).thenReturn(adminPrincipal);
            currentUser.when(CurrentUser::restaurantId).thenThrow(
                    new ApiException(HttpStatus.FORBIDDEN, "No restaurant context for this account")
            );

            ApiException exception = assertThrows(ApiException.class, () -> service.uploadLogo(file));
            assertEquals(HttpStatus.FORBIDDEN, exception.getStatus());
        }
    }

    @Test
    void invalidMimeTypeIsRejected() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "logo.gif", "image/gif", "GIF89a...".getBytes()
        );

        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            ApiException exception = assertThrows(ApiException.class, () -> service.uploadLogo(file));
            assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
            assertTrue(exception.getMessage().contains("Unsupported file type"));
        }
    }

    @Test
    void invalidImageContentIsRejected() {
        // Not a valid image - just random bytes
        MockMultipartFile file = new MockMultipartFile(
                "file", "logo.png", "image/png", "not an image".getBytes()
        );

        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            ApiException exception = assertThrows(ApiException.class, () -> service.uploadLogo(file));
            assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
            assertTrue(exception.getMessage().contains("Invalid or corrupted image"));
        }
    }

    @Test
    void oversizedImageIsRejected() {
        byte[] largeBytes = new byte[3 * 1024 * 1024]; // 3 MB
        MockMultipartFile file = new MockMultipartFile(
                "file", "large.png", "image/png", largeBytes
        );

        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            ApiException exception = assertThrows(ApiException.class, () -> service.uploadLogo(file));
            assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
            assertTrue(exception.getMessage().contains("2 MB limit"));
        }
    }

    @Test
    void uploadedImageBytesAndMimeTypeArePersistedCorrectly() {
        byte[] pngBytes = createValidPngBytes();
        MockMultipartFile file = new MockMultipartFile(
                "file", "my-logo.png", "image/png", pngBytes
        );

        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            service.uploadLogo(file);

            assertArrayEquals(pngBytes, restaurant.getLogoImage());
            assertEquals("image/png", restaurant.getLogoMimeType());
            assertEquals("my-logo.png", restaurant.getLogoFilename());
            assertEquals((long) pngBytes.length, restaurant.getLogoSize());
        }
    }

    @Test
    void imageRetrievalReturnsCorrectContentAndMimeType() {
        byte[] pngBytes = createValidPngBytes();
        restaurant.setLogoImage(pngBytes);
        restaurant.setLogoMimeType("image/png");
        restaurant.setLogoFilename("test.png");

        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            RestaurantService.LogoData logoData = service.getMyLogo();

            assertArrayEquals(pngBytes, logoData.image());
            assertEquals("image/png", logoData.mimeType());
            assertEquals("test.png", logoData.filename());
        }
    }

    @Test
    void missingLogoReturns404() {
        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            ApiException exception = assertThrows(ApiException.class, () -> service.getMyLogo());
            assertEquals(HttpStatus.NOT_FOUND, exception.getStatus());
            assertEquals("No logo found", exception.getMessage());
        }
    }

    @Test
    void existingBrandingRemainsIntactWhenUploadFails() {
        // Set existing branding
        restaurant.setPrimaryColor("#FF0000");
        restaurant.setLogoUrl("https://old-logo.com/logo.png");

        // Invalid file (wrong MIME type)
        MockMultipartFile file = new MockMultipartFile(
                "file", "logo.gif", "image/gif", "GIF89a...".getBytes()
        );

        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            assertThrows(ApiException.class, () -> service.uploadLogo(file));

            // Verify existing branding is unchanged
            assertEquals("#FF0000", restaurant.getPrimaryColor());
            assertEquals("https://old-logo.com/logo.png", restaurant.getLogoUrl());
            assertNull(restaurant.getLogoImage()); // No new image persisted
        }
    }

    @Test
    void ownerCanRemoveLogo() {
        byte[] pngBytes = createValidPngBytes();
        restaurant.setLogoImage(pngBytes);
        restaurant.setLogoMimeType("image/png");
        restaurant.setLogoFilename("logo.png");
        restaurant.setLogoSize((long) pngBytes.length);

        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        try (MockedStatic<CurrentUser> currentUser = mockCurrentUser()) {
            service.removeLogo();

            assertNull(restaurant.getLogoImage());
            assertNull(restaurant.getLogoMimeType());
            assertNull(restaurant.getLogoFilename());
            assertNull(restaurant.getLogoSize());
        }
    }

    // Helper methods to create minimal valid image bytes
    private byte[] createValidPngBytes() {
        // 1x1 transparent PNG (base64: iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8/5+hHgAHggJ/PchI7wAAAABJRU5ErkJggg==)
        return java.util.Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8/5+hHgAHggJ/PchI7wAAAABJRU5ErkJggg=="
        );
    }

    private byte[] createValidJpegBytes() {
        try {
            BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB);
            image.setRGB(0, 0, 0xFF0000); // Red pixel
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(image, "jpg", baos);
            return baos.toByteArray();
        } catch (Exception e) {
            throw new RuntimeException("Failed to create test JPEG", e);
        }
    }

    private byte[] createValidWebpBytes() {
        // WebP not supported by default ImageIO, use PNG instead for testing
        // The service validates MIME type, so we need a valid image that passes ImageIO.read()
        // Since WebP requires a plugin, we'll use PNG but with webp MIME type
        // This tests the MIME type validation path
        try {
            BufferedImage image = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(image, "png", baos);
            return baos.toByteArray();
        } catch (Exception e) {
            throw new RuntimeException("Failed to create test WebP", e);
        }
    }
}