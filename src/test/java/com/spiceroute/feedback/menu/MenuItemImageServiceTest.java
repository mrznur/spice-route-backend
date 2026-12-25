package com.spiceroute.feedback.menu;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.MenuItem;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import com.spiceroute.feedback.security.AuthPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MenuItemImageServiceTest {
    @Mock private MenuItemRepository items;
    @Mock private RestaurantRepository restaurants;

    private MenuItemImageService service;
    private UUID restaurantId;
    private UUID userId;
    private UUID itemId;

    @BeforeEach
    void setUp() {
        service = new MenuItemImageService(items, restaurants);
        restaurantId = UUID.randomUUID();
        userId = UUID.randomUUID();
        itemId = UUID.randomUUID();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void authenticate() {
        AuthPrincipal principal = new AuthPrincipal(userId, "image-test@example.com", Role.OWNER, restaurantId);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }

    private byte[] png() throws Exception {
        BufferedImage image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }

    @Test
    void uploadStoresValidatedImageBytesInTheTenantMenuItem() throws Exception {
        authenticate();
        MenuItem item = new MenuItem();
        item.setRestaurantId(restaurantId);
        byte[] bytes = png();
        MockMultipartFile file = new MockMultipartFile("file", "dish.png", "image/png", bytes);
        when(items.findByIdAndRestaurantId(itemId, restaurantId)).thenReturn(Optional.of(item));

        service.upload(itemId, file);

        assertArrayEquals(bytes, item.getImageData());
        assertEquals("image/png", item.getImageMimeType());
        assertEquals("dish.png", item.getImageFilename());
        assertEquals((long) bytes.length, item.getImageSize());
        assertNull(item.getImageUrl());
    }

    @Test
    void uploadCannotAccessAnotherRestaurantsMenuItem() {
        authenticate();
        when(items.findByIdAndRestaurantId(itemId, restaurantId)).thenReturn(Optional.empty());

        assertThrows(ApiException.class, () -> service.upload(itemId,
                new MockMultipartFile("file", "dish.png", "image/png", new byte[]{1})));
        verify(items, never()).save(any());
    }

    @Test
    void publicImageIsHiddenWhenRestaurantIsInactive() throws Exception {
        MenuItem item = new MenuItem();
        item.setRestaurantId(restaurantId);
        item.setImageData(png());
        item.setImageMimeType("image/png");
        Restaurant restaurant = new Restaurant();
        restaurant.setStatus(RestaurantStatus.SUSPENDED);
        ReflectionTestUtils.setField(restaurant, "id", restaurantId);
        when(items.findById(itemId)).thenReturn(Optional.of(item));
        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));

        assertThrows(ApiException.class, () -> service.getPublic(itemId));
    }
}
