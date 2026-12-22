package com.spiceroute.feedback.publicapi;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.*;
import com.spiceroute.feedback.menu.MenuCategoryRepository;
import com.spiceroute.feedback.menu.MenuItemRepository;
import com.spiceroute.feedback.repository.BranchRepository;
import com.spiceroute.feedback.repository.DiningTableRepository;
import com.spiceroute.feedback.repository.RestaurantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PublicMenuServiceTest {
    private final DiningTableRepository tables = mock(DiningTableRepository.class);
    private final BranchRepository branches = mock(BranchRepository.class);
    private final RestaurantRepository restaurants = mock(RestaurantRepository.class);
    private final MenuCategoryRepository categories = mock(MenuCategoryRepository.class);
    private final MenuItemRepository items = mock(MenuItemRepository.class);

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID branchId = UUID.randomUUID();
    private final UUID tableId = UUID.randomUUID();
    private final UUID categoryId = UUID.randomUUID();
    private final String qrToken = "public-menu-qr-token";
    private PublicMenuService service;

    @BeforeEach
    void setUp() {
        service = new PublicMenuService(tables, branches, restaurants, categories, items);

        DiningTable table = new DiningTable();
        ReflectionTestUtils.setField(table, "id", tableId);
        table.setRestaurantId(restaurantId);
        table.setBranchId(branchId);
        table.setLabel("Table 4");
        table.setQrToken(qrToken);
        table.setActive(true);

        Branch branch = new Branch();
        ReflectionTestUtils.setField(branch, "id", branchId);
        branch.setRestaurantId(restaurantId);
        branch.setName("Dhanmondi");
        branch.setActive(true);

        Restaurant restaurant = new Restaurant();
        ReflectionTestUtils.setField(restaurant, "id", restaurantId);
        restaurant.setName("SpiceRoute");
        restaurant.setStatus(RestaurantStatus.ACTIVE);
        restaurant.setSlug("spiceroute");

        when(tables.findByQrToken(qrToken)).thenReturn(Optional.of(table));
        when(branches.findById(branchId)).thenReturn(Optional.of(branch));
        when(restaurants.findById(restaurantId)).thenReturn(Optional.of(restaurant));
    }

    @Test
    void returnsOnlyActiveCategoriesAndAvailableActiveItemsForQrRestaurant() {
        MenuCategory category = new MenuCategory();
        ReflectionTestUtils.setField(category, "id", categoryId);
        category.setRestaurantId(restaurantId);
        category.setName("Main Course");
        category.setActive(true);

        MenuItem available = new MenuItem();
        ReflectionTestUtils.setField(available, "id", UUID.randomUUID());
        available.setRestaurantId(restaurantId);
        available.setCategoryId(categoryId);
        available.setName("Chicken Biryani");
        available.setPrice(new BigDecimal("320.00"));
        available.setActive(true);
        available.setAvailable(true);

        when(categories.findByRestaurantIdAndActiveTrueOrderBySortOrderAscNameAsc(restaurantId))
                .thenReturn(List.of(category));
        when(items.findByRestaurantIdAndCategoryIdAndActiveTrueAndAvailableTrueOrderBySortOrderAscNameAsc(
                restaurantId, categoryId)).thenReturn(List.of(available));

        PublicMenuResponse response = service.getMenu(qrToken);

        assertEquals("SpiceRoute", response.restaurantName());
        assertEquals("Dhanmondi", response.branchName());
        assertEquals("Table 4", response.tableLabel());
        assertEquals(1, response.categories().size());
        assertEquals("Main Course", response.categories().get(0).name());
        assertEquals(1, response.categories().get(0).items().size());
        assertEquals("Chicken Biryani", response.categories().get(0).items().get(0).name());
        verify(categories).findByRestaurantIdAndActiveTrueOrderBySortOrderAscNameAsc(restaurantId);
    }

    @Test
    void inactiveOrUnknownQrDoesNotExposeMenu() {
        when(tables.findByQrToken(qrToken)).thenReturn(Optional.empty());

        ApiException exception = assertThrows(ApiException.class, () -> service.getMenu(qrToken));

        assertEquals(404, exception.getStatus().value());
        verifyNoInteractions(categories, items);
    }
}
