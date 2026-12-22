package com.spiceroute.feedback.publicapi;

import com.spiceroute.feedback.domain.MenuItem;
import java.math.BigDecimal;
import java.util.UUID;

public record PublicMenuItem(UUID id, String name, String description, BigDecimal price, String imageUrl) {
    public static PublicMenuItem from(MenuItem item) {
        return new PublicMenuItem(item.getId(), item.getName(), item.getDescription(),
                item.getPrice(), item.getImageUrl());
    }
}
