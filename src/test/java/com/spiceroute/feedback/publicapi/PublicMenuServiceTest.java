package com.spiceroute.feedback.publicapi;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.*;
import com.spiceroute.feedback.menu.BranchMenuItemOverrideRepository;
import com.spiceroute.feedback.menu.MenuCategoryRepository;
import com.spiceroute.feedback.menu.MenuItemRepository;
import com.spiceroute.feedback.branch.BranchRepository;
import com.spiceroute.feedback.table.DiningTableRepository;
import com.spiceroute.feedback.dining.DiningOrderItemRepository;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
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
    private final BranchMenuItemOverrideRepository overrides = mock(BranchMenuItemOverrideRepository.class);
    private final DiningOrderItemRepository orderItems = mock(DiningOrderItemRepository.class);

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID branchId = UUID.randomUUID();
    private final UUID tableId = UUID.randomUUID();
    private final UUID categoryId = UUID.randomUUID();
    private final String qrToken = "public-menu-qr-token";
    private PublicMenuService service;

    @BeforeEach
    void setUp() {
        service = new PublicMenuService(tables, branches, restaurants, categories, items, overrides, orderItems);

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

    private MenuCategory category() {
        MenuCategory category = new MenuCategory();
        ReflectionTestUtils.setField(category, "id", categoryId);
        category.setRestaurantId(restaurantId);
        category.setName("Main Course");
        category.setActive(true);
        return category;
    }

    private MenuItem menuItem(String name, BigDecimal price, boolean available) {
        MenuItem item = new MenuItem();
        ReflectionTestUtils.setField(item, "id", UUID.randomUUID());
        item.setRestaurantId(restaurantId);
        item.setCategoryId(categoryId);
        item.setName(name);
        item.setPrice(price);
        item.setActive(true);
        item.setAvailable(available);
        return item;
    }

    @Test
    void returnsOnlyActiveCategoriesAndAvailableActiveItemsForQrBranch() {
        MenuItem available = menuItem("Chicken Biryani", new BigDecimal("320.00"), true);
        MenuItem unavailable = menuItem("Beef Tehari", new BigDecimal("350.00"), false);

        when(categories.findByRestaurantIdAndActiveTrueOrderBySortOrderAscNameAsc(restaurantId))
                .thenReturn(List.of(category()));
        when(items.findByRestaurantIdAndCategoryIdAndActiveTrueOrderBySortOrderAscNameAsc(
                restaurantId, categoryId)).thenReturn(List.of(available, unavailable));
        when(overrides.findByBranchIdAndMenuItemIdIn(eq(branchId), anyCollection()))
                .thenReturn(List.of());

        PublicMenuResponse response = service.getMenu(qrToken);

        assertEquals("SpiceRoute", response.restaurantName());
        assertEquals("Dhanmondi", response.branchName());
        assertEquals("Table 4", response.tableLabel());
        assertEquals(1, response.categories().size());
        assertEquals("Main Course", response.categories().get(0).name());
        assertEquals(1, response.categories().get(0).items().size());
        assertEquals("Chicken Biryani", response.categories().get(0).items().get(0).name());
        assertEquals(new BigDecimal("320.00"), response.categories().get(0).items().get(0).price());
    }

    @Test
    void branchOverrideCanChangePriceAndAvailabilityWithoutChangingSharedCatalog() {
        MenuItem item = menuItem("Chicken Biryani", new BigDecimal("320.00"), true);
        BranchMenuItemOverride override = new BranchMenuItemOverride();
        override.setBranchId(branchId);
        override.setMenuItemId(item.getId());
        override.setPrice(new BigDecimal("345.00"));
        override.setAvailable(false);

        when(categories.findByRestaurantIdAndActiveTrueOrderBySortOrderAscNameAsc(restaurantId))
                .thenReturn(List.of(category()));
        when(items.findByRestaurantIdAndCategoryIdAndActiveTrueOrderBySortOrderAscNameAsc(
                restaurantId, categoryId)).thenReturn(List.of(item));
        when(overrides.findByBranchIdAndMenuItemIdIn(eq(branchId), anyCollection()))
                .thenReturn(List.of(override));

        PublicMenuResponse response = service.getMenu(qrToken);

        assertTrue(response.categories().get(0).items().isEmpty());
        assertEquals(new BigDecimal("320.00"), item.getPrice());
    }

    @Test
    void branchOverrideCanSetBranchPriceAndKeepItemAvailable() {
        MenuItem item = menuItem("Chicken Biryani", new BigDecimal("320.00"), true);
        BranchMenuItemOverride override = new BranchMenuItemOverride();
        override.setBranchId(branchId);
        override.setMenuItemId(item.getId());
        override.setPrice(new BigDecimal("345.00"));

        when(categories.findByRestaurantIdAndActiveTrueOrderBySortOrderAscNameAsc(restaurantId))
                .thenReturn(List.of(category()));
        when(items.findByRestaurantIdAndCategoryIdAndActiveTrueOrderBySortOrderAscNameAsc(
                restaurantId, categoryId)).thenReturn(List.of(item));
        when(overrides.findByBranchIdAndMenuItemIdIn(eq(branchId), anyCollection()))
                .thenReturn(List.of(override));

        PublicMenuResponse response = service.getMenu(qrToken);

        assertEquals(new BigDecimal("345.00"), response.categories().get(0).items().get(0).price());
        assertEquals(new BigDecimal("320.00"), item.getPrice());
    }


    @Test
    void showsBranchPopularityAndMenuBasedPairings() {
        MenuCategory drinks = new MenuCategory();
        UUID drinksCategoryId = UUID.randomUUID();
        ReflectionTestUtils.setField(drinks, "id", drinksCategoryId);
        drinks.setRestaurantId(restaurantId);
        drinks.setName("Drinks");
        drinks.setActive(true);

        MenuItem biryani = menuItem("Chicken Biryani", new BigDecimal("320.00"), true);
        MenuItem borhani = menuItem("Borhani", new BigDecimal("90.00"), true);
        ReflectionTestUtils.setField(borhani, "categoryId", drinksCategoryId);

        when(categories.findByRestaurantIdAndActiveTrueOrderBySortOrderAscNameAsc(restaurantId))
                .thenReturn(List.of(category(), drinks));
        when(items.findByRestaurantIdAndCategoryIdAndActiveTrueOrderBySortOrderAscNameAsc(
                restaurantId, categoryId)).thenReturn(List.of(biryani));
        when(items.findByRestaurantIdAndCategoryIdAndActiveTrueOrderBySortOrderAscNameAsc(
                restaurantId, drinksCategoryId)).thenReturn(List.of(borhani));
        when(overrides.findByBranchIdAndMenuItemIdIn(eq(branchId), anyCollection()))
                .thenReturn(List.of());
        when(orderItems.findBranchItemSales(eq(restaurantId), eq(branchId), any()))
                .thenReturn(List.<Object[]>of(new Object[]{biryani.getId(), 8L}));
        when(orderItems.findRestaurantItemSales(eq(restaurantId), any()))
                .thenReturn(List.<Object[]>of(new Object[]{biryani.getId(), 8L}));

        PublicMenuResponse response = service.getMenu(qrToken);
        PublicMenuItem recommended = response.categories().get(0).items().get(0);

        assertEquals("Popular here", recommended.popularityLabel());
        assertEquals(1, recommended.recommendations().size());
        assertEquals("Borhani", recommended.recommendations().get(0).name());
        assertEquals("Pairs well with this", recommended.recommendations().get(0).label());
    }

    @Test
    void usesRestaurantPopularityWhenBranchHasInsufficientSales() {
        MenuItem item = menuItem("Chicken Biryani", new BigDecimal("320.00"), true);
        when(categories.findByRestaurantIdAndActiveTrueOrderBySortOrderAscNameAsc(restaurantId))
                .thenReturn(List.of(category()));
        when(items.findByRestaurantIdAndCategoryIdAndActiveTrueOrderBySortOrderAscNameAsc(
                restaurantId, categoryId)).thenReturn(List.of(item));
        when(overrides.findByBranchIdAndMenuItemIdIn(eq(branchId), anyCollection()))
                .thenReturn(List.of());
        when(orderItems.findBranchItemSales(eq(restaurantId), eq(branchId), any()))
                .thenReturn(List.of());
        when(orderItems.findRestaurantItemSales(eq(restaurantId), any()))
                .thenReturn(List.<Object[]>of(new Object[]{item.getId(), 7L}));

        PublicMenuResponse response = service.getMenu(qrToken);

        assertEquals("Popular across our branches",
                response.categories().get(0).items().get(0).popularityLabel());
    }

    @Test
    void inactiveOrUnknownQrDoesNotExposeMenu() {
        when(tables.findByQrToken(qrToken)).thenReturn(Optional.empty());

        ApiException exception = assertThrows(ApiException.class, () -> service.getMenu(qrToken));

        assertEquals(404, exception.getStatus().value());
        verifyNoInteractions(categories, items, overrides);
    }
}
