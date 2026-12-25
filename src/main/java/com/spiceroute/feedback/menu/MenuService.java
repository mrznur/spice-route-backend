package com.spiceroute.feedback.menu;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.MenuCategory;
import com.spiceroute.feedback.domain.MenuItem;
import com.spiceroute.feedback.security.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@Service
public class MenuService {
    private final MenuCategoryRepository categories;
    private final MenuItemRepository items;

    public MenuService(MenuCategoryRepository categories, MenuItemRepository items) {
        this.categories = categories;
        this.items = items;
    }

    @Transactional(readOnly = true)
    public List<MenuCategoryResponse> listCategories() {
        return categories.findByRestaurantIdOrderBySortOrderAscNameAsc(CurrentUser.restaurantId())
                .stream().map(MenuCategoryResponse::from).toList();
    }

    @Transactional
    public MenuCategoryResponse createCategory(MenuCategoryRequest request) {
        UUID restaurantId = CurrentUser.restaurantId();
        String name = request.name().trim();
        if (categories.existsByRestaurantIdAndNameIgnoreCase(restaurantId, name)) {
            throw new ApiException(HttpStatus.CONFLICT, "A menu category with this name already exists");
        }
        MenuCategory category = new MenuCategory();
        category.setRestaurantId(restaurantId);
        category.setName(name);
        category.setSortOrder(request.sortOrder() == null ? 0 : request.sortOrder());
        if (request.active() != null) category.setActive(request.active());
        return MenuCategoryResponse.from(categories.save(category));
    }

    @Transactional
    public MenuCategoryResponse updateCategory(UUID id, MenuCategoryRequest request) {
        MenuCategory category = requireCategory(id);
        String name = request.name().trim();
        if (!name.equalsIgnoreCase(category.getName())
                && categories.existsByRestaurantIdAndNameIgnoreCase(CurrentUser.restaurantId(), name)) {
            throw new ApiException(HttpStatus.CONFLICT, "A menu category with this name already exists");
        }
        category.setName(name);
        if (request.sortOrder() != null) category.setSortOrder(request.sortOrder());
        if (request.active() != null) category.setActive(request.active());
        return MenuCategoryResponse.from(category);
    }

    @Transactional(readOnly = true)
    public List<MenuItemResponse> listItems(UUID categoryId) {
        UUID restaurantId = CurrentUser.restaurantId();
        if (categoryId != null) requireCategory(categoryId);
        List<MenuItem> result = categoryId == null
                ? items.findByRestaurantIdOrderBySortOrderAscNameAsc(restaurantId)
                : items.findByRestaurantIdAndCategoryIdOrderBySortOrderAscNameAsc(restaurantId, categoryId);
        return result.stream().map(MenuItemResponse::from).toList();
    }

    @Transactional
    public MenuItemResponse createItem(MenuItemRequest request) {
        MenuItem item = new MenuItem();
        item.setRestaurantId(CurrentUser.restaurantId());
        apply(item, request);
        return MenuItemResponse.from(items.save(item));
    }

    @Transactional
    public MenuItemResponse updateItem(UUID id, MenuItemRequest request) {
        MenuItem item = items.findByIdAndRestaurantId(id, CurrentUser.restaurantId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Menu item not found"));
        apply(item, request);
        return MenuItemResponse.from(item);
    }

    private void apply(MenuItem item, MenuItemRequest request) {
        MenuCategory category = requireCategory(request.categoryId());
        if (!category.isActive()) {
            throw new ApiException(HttpStatus.CONFLICT, "Cannot assign an item to an inactive category");
        }
        if (request.imageUrl() != null && !request.imageUrl().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "External image URLs are not supported. Upload the image file instead.");
        }
        BigDecimal discount = request.discountPercent() == null ? BigDecimal.ZERO : request.discountPercent();
        if (discount.compareTo(BigDecimal.ZERO) < 0 || discount.compareTo(new BigDecimal("100")) > 0) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Discount must be between 0 and 100 percent.");
        }
        item.setCategoryId(category.getId());
        item.setName(request.name().trim());
        item.setDescription(request.description() == null ? null : request.description().trim());
        item.setPrice(request.price());
        item.setDiscountPercent(discount);
        item.setImageUrl(null);
        if (request.active() != null) item.setActive(request.active());
        if (request.available() != null) item.setAvailable(request.available());
        if (request.sortOrder() != null) item.setSortOrder(request.sortOrder());
    }

    private MenuCategory requireCategory(UUID id) {
        return categories.findByIdAndRestaurantId(id, CurrentUser.restaurantId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Menu category not found"));
    }
}