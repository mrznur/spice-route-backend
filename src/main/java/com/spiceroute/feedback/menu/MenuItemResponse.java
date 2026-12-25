package com.spiceroute.feedback.menu;

import com.spiceroute.feedback.domain.MenuItem;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record MenuItemResponse(
        UUID id, UUID categoryId, String name, String description, BigDecimal price,
        BigDecimal discountPercent, BigDecimal discountedPrice, String imageUrl,
        boolean active, boolean available, int sortOrder, Instant createdAt, Instant updatedAt
) {
    public static MenuItemResponse from(MenuItem item) {
        String imageUrl = item.hasImage() ? "/api/public/menu-items/" + item.getId() + "/image" : null;
        return new MenuItemResponse(item.getId(), item.getCategoryId(), item.getName(),
                item.getDescription(), item.getPrice(), item.getDiscountPercent(),
                item.getDiscountedPrice(), imageUrl, item.isActive(), item.isAvailable(),
                item.getSortOrder(), item.getCreatedAt(), item.getUpdatedAt());
    }
}