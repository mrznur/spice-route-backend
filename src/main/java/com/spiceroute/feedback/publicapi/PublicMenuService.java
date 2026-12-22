package com.spiceroute.feedback.publicapi;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.DiningTable;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.repository.BranchRepository;
import com.spiceroute.feedback.repository.DiningTableRepository;
import com.spiceroute.feedback.repository.MenuCategoryRepository;
import com.spiceroute.feedback.repository.MenuItemRepository;
import com.spiceroute.feedback.repository.RestaurantRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class PublicMenuService {
    private final DiningTableRepository tables;
    private final BranchRepository branches;
    private final RestaurantRepository restaurants;
    private final MenuCategoryRepository categories;
    private final MenuItemRepository items;

    public PublicMenuService(DiningTableRepository tables, BranchRepository branches,
                             RestaurantRepository restaurants, MenuCategoryRepository categories,
                             MenuItemRepository items) {
        this.tables = tables;
        this.branches = branches;
        this.restaurants = restaurants;
        this.categories = categories;
        this.items = items;
    }

    /** Returns only sellable menu entries for the restaurant owning this active table QR. */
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
                .map(category -> PublicMenuCategory.from(category, items
                        .findByRestaurantIdAndCategoryIdAndActiveTrueAndAvailableTrueOrderBySortOrderAscNameAsc(
                                restaurant.getId(), category.getId())
                        .stream().map(PublicMenuItem::from).toList()))
                .toList();

        return new PublicMenuResponse(restaurant.getName(), branch.getName(), table.getLabel(),
                restaurant.getLogoUrl(), restaurant.getPrimaryColor(), restaurant.getSlug(), result);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "QR code not found or inactive");
    }
}
