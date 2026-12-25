package com.spiceroute.feedback.menu;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.MenuItem;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import com.spiceroute.feedback.security.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.nio.file.Path;
import java.util.UUID;

@Service
public class MenuItemImageService {
    private final MenuItemRepository items;
    private final RestaurantRepository restaurants;
    private final MenuItemImageValidationService validation = new MenuItemImageValidationService();

    public MenuItemImageService(MenuItemRepository items, RestaurantRepository restaurants) {
        this.items = items;
        this.restaurants = restaurants;
    }

    @Transactional
    public void upload(UUID itemId, MultipartFile file) {
        MenuItem item = items.findByIdAndRestaurantId(itemId, CurrentUser.restaurantId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Menu item not found."));
        byte[] bytes = validation.validateAndRead(file);
        item.setImageData(bytes);
        item.setImageMimeType(file.getContentType());
        String original = Path.of(file.getOriginalFilename()).getFileName().toString();
        item.setImageFilename(original.length() > 255 ? original.substring(original.length() - 255) : original);
        item.setImageSize((long) bytes.length);
        item.setImageUrl(null);
    }

    @Transactional
    public void remove(UUID itemId) {
        MenuItem item = items.findByIdAndRestaurantId(itemId, CurrentUser.restaurantId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Menu item not found."));
        clear(item);
    }

    @Transactional(readOnly = true)
    public ImageData getForOwner(UUID itemId) {
        MenuItem item = items.findByIdAndRestaurantId(itemId, CurrentUser.restaurantId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Menu item not found."));
        return imageData(item);
    }

    @Transactional(readOnly = true)
    public ImageData getPublic(UUID itemId) {
        MenuItem item = items.findById(itemId)
                .filter(MenuItem::isActive)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Menu item image not found."));
        Restaurant restaurant = restaurants.findById(item.getRestaurantId())
                .filter(value -> value.getStatus() == RestaurantStatus.ACTIVE)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Menu item image not found."));
        return imageData(item);
    }

    private ImageData imageData(MenuItem item) {
        if (!item.hasImage() || item.getImageMimeType() == null) {
            throw new ApiException(HttpStatus.NOT_FOUND, "No menu item image found.");
        }
        return new ImageData(item.getImageData(), item.getImageMimeType(), item.getImageFilename());
    }

    private void clear(MenuItem item) {
        item.setImageData(null);
        item.setImageMimeType(null);
        item.setImageFilename(null);
        item.setImageSize(null);
        item.setImageUrl(null);
    }

    public record ImageData(byte[] bytes, String mimeType, String filename) {}
}