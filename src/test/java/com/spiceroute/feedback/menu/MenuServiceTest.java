package com.spiceroute.feedback.menu;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.MenuCategory;
import com.spiceroute.feedback.domain.MenuItem;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.repository.MenuCategoryRepository;
import com.spiceroute.feedback.repository.MenuItemRepository;
import com.spiceroute.feedback.security.AuthPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class MenuServiceTest {
    @Mock private MenuCategoryRepository categories;
    @Mock private MenuItemRepository items;
    @InjectMocks private MenuService service;

    private UUID restaurantId;
    private UUID foreignRestaurantId;
    private UUID categoryId;
    private UUID itemId;
    private UUID userId;

    @BeforeEach
    void setUp() {
        restaurantId = UUID.randomUUID();
        foreignRestaurantId = UUID.randomUUID();
        categoryId = UUID.randomUUID();
        itemId = UUID.randomUUID();
        userId = UUID.randomUUID();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void authenticate(Role role, UUID tenantId) {
        AuthPrincipal principal = new AuthPrincipal(userId, "menu-test@example.com", role, tenantId);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }

    private MenuCategory category(UUID tenantId, boolean active) {
        MenuCategory category = new MenuCategory();
        category.setRestaurantId(tenantId);
        category.setName("Main course");
        category.setActive(active);
        return category;
    }

    private MenuItemRequest itemRequest(UUID requestedCategoryId) {
        return new MenuItemRequest(requestedCategoryId, "Chicken Biryani",
                "Spiced rice", new BigDecimal("250.00"), null,
                true, true, 0);
    }

    @Test
    void ownerCreatesCategoryInsideAuthenticatedRestaurant() {
        authenticate(Role.OWNER, restaurantId);
        when(categories.existsByRestaurantIdAndNameIgnoreCase(restaurantId, "Main course"))
                .thenReturn(false);
        when(categories.save(any(MenuCategory.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        MenuCategoryResponse response = service.createCategory(
                new MenuCategoryRequest(" Main course ", 2, true));

        assertEquals("Main course", response.name());
        assertEquals(2, response.sortOrder());
        verify(categories).save(argThat(saved ->
                restaurantId.equals(saved.getRestaurantId())
                        && "Main course".equals(saved.getName())));
    }

    @Test
    void duplicateCategoryNameIsRejectedWithinRestaurant() {
        authenticate(Role.OWNER, restaurantId);
        when(categories.existsByRestaurantIdAndNameIgnoreCase(restaurantId, "Main course"))
                .thenReturn(true);

        assertThrows(ApiException.class,
                () -> service.createCategory(new MenuCategoryRequest("Main course", null, null)));
        verify(categories, never()).save(any(MenuCategory.class));
    }

    @Test
    void itemCannotReferenceCategoryFromAnotherRestaurant() {
        authenticate(Role.OWNER, restaurantId);
        when(categories.findByIdAndRestaurantId(categoryId, restaurantId))
                .thenReturn(Optional.empty());

        assertThrows(ApiException.class, () -> service.createItem(itemRequest(categoryId)));
        verify(items, never()).save(any(MenuItem.class));
    }

    @Test
    void itemCannotBeAssignedToInactiveCategory() {
        authenticate(Role.OWNER, restaurantId);
        when(categories.findByIdAndRestaurantId(categoryId, restaurantId))
                .thenReturn(Optional.of(category(restaurantId, false)));

        assertThrows(ApiException.class, () -> service.createItem(itemRequest(categoryId)));
        verify(items, never()).save(any(MenuItem.class));
    }

    @Test
    void managerCanReadOnlyTheirRestaurantMenu() {
        authenticate(Role.MANAGER, restaurantId);
        when(categories.findByRestaurantIdOrderBySortOrderAscNameAsc(restaurantId))
                .thenReturn(List.of(category(restaurantId, true)));

        List<MenuCategoryResponse> result = service.listCategories();

        assertEquals(1, result.size());
        verify(categories).findByRestaurantIdOrderBySortOrderAscNameAsc(restaurantId);
        verify(categories, never()).findByRestaurantIdOrderBySortOrderAscNameAsc(foreignRestaurantId);
    }

    @Test
    void itemUpdateCannotTargetAnotherRestaurantsItem() {
        authenticate(Role.OWNER, restaurantId);
        when(items.findByIdAndRestaurantId(itemId, restaurantId)).thenReturn(Optional.empty());

        assertThrows(ApiException.class, () -> service.updateItem(itemId, itemRequest(categoryId)));
        verify(items, never()).save(any(MenuItem.class));
    }

    @Test
    void itemCanBeMovedToAnotherCategoryInSameRestaurant() {
        authenticate(Role.OWNER, restaurantId);
        MenuItem item = new MenuItem();
        item.setRestaurantId(restaurantId);
        item.setCategoryId(UUID.randomUUID());
        when(items.findByIdAndRestaurantId(itemId, restaurantId)).thenReturn(Optional.of(item));
        MenuCategory targetCategory = category(restaurantId, true);
        ReflectionTestUtils.setField(targetCategory, "id", categoryId);
        when(categories.findByIdAndRestaurantId(categoryId, restaurantId))
                .thenReturn(Optional.of(targetCategory));

        MenuItemResponse response = service.updateItem(itemId, itemRequest(categoryId));

        assertEquals(categoryId, response.categoryId());
        assertEquals("Chicken Biryani", response.name());
    }
}