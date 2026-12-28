package com.spiceroute.feedback.publicapi;

import com.spiceroute.feedback.domain.BranchMenuItemOverride;
import com.spiceroute.feedback.domain.MenuItem;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;

public record PublicMenuItem(
        UUID id,
        String name,
        String description,
        BigDecimal price,
        BigDecimal originalPrice,
        BigDecimal discountPercent,
        String imageUrl,
        String popularityLabel,
        List<PublicMenuRecommendation> recommendations
) {
    public PublicMenuItem {
        recommendations = recommendations == null ? List.of() : List.copyOf(recommendations);
    }

    public static PublicMenuItem from(MenuItem item, BranchMenuItemOverride override) {
        BigDecimal basePrice = override != null && override.getPrice() != null
                ? override.getPrice() : item.getPrice();
        BigDecimal discount = item.getDiscountPercent();
        BigDecimal effectivePrice = basePrice.multiply(BigDecimal.ONE.subtract(
                discount.divide(new BigDecimal("100"), 4, RoundingMode.HALF_UP)))
                .setScale(2, RoundingMode.HALF_UP);
        String imageUrl = item.hasImage() ? "/api/public/menu-items/" + item.getId() + "/image" : null;
        return new PublicMenuItem(item.getId(), item.getName(), item.getDescription(),
                effectivePrice, discount.signum() > 0 ? basePrice : null, discount, imageUrl,
                null, List.of());
    }

    public PublicMenuItem withRecommendations(
            String popularity,
            List<PublicMenuRecommendation> relatedItems) {
        return new PublicMenuItem(id, name, description, price, originalPrice, discountPercent,
                imageUrl, popularity, relatedItems);
    }
}
