package com.spiceroute.feedback.publicapi;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.BranchMenuItemOverride;
import com.spiceroute.feedback.domain.DiningTable;
import com.spiceroute.feedback.domain.MenuItem;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.branch.BranchRepository;
import com.spiceroute.feedback.table.DiningTableRepository;
import com.spiceroute.feedback.menu.BranchMenuItemOverrideRepository;
import com.spiceroute.feedback.menu.MenuCategoryRepository;
import com.spiceroute.feedback.menu.MenuItemRepository;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class PublicMenuService {
    private final DiningTableRepository tables;
    private final BranchRepository branches;
    private final RestaurantRepository restaurants;
    private final MenuCategoryRepository categories;
    private final MenuItemRepository items;
    private final BranchMenuItemOverrideRepository overrides;

    public PublicMenuService(DiningTableRepository tables, BranchRepository branches,
                             RestaurantRepository restaurants, MenuCategoryRepository categories,
                             MenuItemRepository items, BranchMenuItemOverrideRepository overrides) {
        this.tables = tables;
        this.branches = branches;
        this.restaurants = restaurants;
        this.categories = categories;
        this.items = items;
        this.overrides = overrides;
    }

    /** Returns only sellable menu entries for the restaurant and branch owning this active table QR. */
    @Transactional(readOnly = true)
    public PublicMenuResponse getMenu(String qrToken) {
        DiningTable table = tables.findByQrToken(qrToken).filter(DiningTable::isActive)
                .orElseThrow(PublicMenuService::notFound);
        Branch branch = branches.findById(table.getBranchId()).filter(Branch::isActive)
                .filter(value -> value.getRestaurantId().equals(table.getRestaurantId()))
                .orElseThrow(PublicMenuService::notFound);
        Restaurant restaurant = restaurants.findById(table.getRestaurantId())
                .filter(value -> value.getStatus() == RestaurantStatus.ACTIVE)
                .orElseThrow(PublicMenuService::notFound);

        List<PublicMenuCategory> result = categories
                .findByRestaurantIdAndActiveTrueOrderBySortOrderAscNameAsc(restaurant.getId())
                .stream()
                .map(category -> {
                    List<MenuItem> categoryItems = items
                            .findByRestaurantIdAndCategoryIdAndActiveTrueOrderBySortOrderAscNameAsc(
                                    restaurant.getId(), category.getId());
                    if (categoryItems.isEmpty()) {
                        return PublicMenuCategory.from(category, List.of());
                    }

                    Map<UUID, BranchMenuItemOverride> branchOverrides = overrides
                            .findByBranchIdAndMenuItemIdIn(branch.getId(),
                                    categoryItems.stream().map(MenuItem::getId).toList())
                            .stream()
                            .collect(Collectors.toMap(
                                    BranchMenuItemOverride::getMenuItemId, Function.identity()));

                    List<PublicMenuItem> sellableItems = categoryItems.stream()
                            .filter(item -> {
                                BranchMenuItemOverride override = branchOverrides.get(item.getId());
                                return override == null || override.getAvailable() == null
                                        ? item.isAvailable() : override.getAvailable();
                            })
                            .map(item -> PublicMenuItem.from(item, branchOverrides.get(item.getId())))
                            .toList();
                    return PublicMenuCategory.from(category, sellableItems);
                })
                .toList();

        return new PublicMenuResponse(restaurant.getName(), branch.getName(), table.getLabel(),
                restaurant.getLogoUrl(), restaurant.getPrimaryColor(), restaurant.getSlug(), result);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "QR code not found or inactive");
    }
}
