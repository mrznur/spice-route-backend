package com.spiceroute.feedback.publicapi;

import com.spiceroute.feedback.domain.BranchMenuItemOverride;
import com.spiceroute.feedback.domain.MenuItem;
import java.math.BigDecimal;
import java.util.UUID;

public record PublicMenuItem(UUID id, String name, String description, BigDecimal price, String imageUrl) {
    public static PublicMenuItem from(MenuItem item, BranchMenuItemOverride override) {
        BigDecimal effectivePrice = override != null && override.getPrice() != null
                ? override.getPrice() : item.getPrice();
        String imageUrl = item.hasImage() ? "/api/public/menu-items/" + item.getId() + "/image" : null;
        return new PublicMenuItem(item.getId(), item.getName(), item.getDescription(),
                effectivePrice, imageUrl);
    }
}