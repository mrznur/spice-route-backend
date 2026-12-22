package com.spiceroute.feedback.menu;
import com.spiceroute.feedback.domain.MenuCategory;
import java.time.Instant;
import java.util.UUID;
public record MenuCategoryResponse(UUID id,String name,int sortOrder,boolean active,Instant createdAt) {
 public static MenuCategoryResponse from(MenuCategory c) { return new MenuCategoryResponse(c.getId(),c.getName(),c.getSortOrder(),c.isActive(),c.getCreatedAt()); }
}