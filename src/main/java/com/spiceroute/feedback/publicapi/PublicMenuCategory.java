package com.spiceroute.feedback.publicapi;

import com.spiceroute.feedback.domain.MenuCategory;
import java.util.List;
import java.util.UUID;

public record PublicMenuCategory(UUID id, String name, List<PublicMenuItem> items) {
    public static PublicMenuCategory from(MenuCategory category, List<PublicMenuItem> items) {
        return new PublicMenuCategory(category.getId(), category.getName(), List.copyOf(items));
    }
}
