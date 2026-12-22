package com.spiceroute.feedback.menu;

import com.spiceroute.feedback.domain.MenuItem;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record MenuItemResponse(
        UUID id, UUID categoryId, String name, String description, BigDecimal price,
        String imageUrl, boolean active, boolean available, int sortOrder,
        Instant createdAt, Instant updatedAt
) {
    public static MenuItemResponse from(MenuItem item) {
        return new MenuItemResponse(item.getId(), item.getCategoryId(), item.getName(),
                item.getDescription(), item.getPrice(), item.getImageUrl(), item.isActive(),
                item.isAvailable(), item.getSortOrder(), item.getCreatedAt(), item.getUpdatedAt());
    }
}