package com.spiceroute.feedback.publicapi;

import java.util.List;

public record PublicMenuResponse(
        String restaurantName,
        String branchName,
        String tableLabel,
        String logoUrl,
        String primaryColor,
        String restaurantSlug,
        List<PublicMenuCategory> categories
) {
    public PublicMenuResponse {
        categories = List.copyOf(categories);
    }
}
