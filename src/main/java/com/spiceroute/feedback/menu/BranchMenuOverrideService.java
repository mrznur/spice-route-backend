package com.spiceroute.feedback.menu;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.BranchMenuItemOverride;
import com.spiceroute.feedback.domain.MenuItem;
import com.spiceroute.feedback.branch.BranchService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class BranchMenuOverrideService {
    private final BranchService branches;
    private final MenuItemRepository menuItems;
    private final BranchMenuItemOverrideRepository overrides;

    public BranchMenuOverrideService(
            BranchService branches,
            MenuItemRepository menuItems,
            BranchMenuItemOverrideRepository overrides) {
        this.branches = branches;
        this.menuItems = menuItems;
        this.overrides = overrides;
    }

    @Transactional(readOnly = true)
    public List<BranchMenuOverrideResponse> list(UUID branchId) {
        Branch branch = branches.requireAccessible(branchId);
        List<MenuItem> items = menuItems.findByRestaurantIdOrderBySortOrderAscNameAsc(
                branch.getRestaurantId());
        if (items.isEmpty()) {
            return List.of();
        }
        Map<UUID, BranchMenuItemOverride> byItem = overrides
                .findByBranchIdAndMenuItemIdIn(branchId,
                        items.stream().map(MenuItem::getId).toList())
                .stream().collect(Collectors.toMap(
                        BranchMenuItemOverride::getMenuItemId, Function.identity()));
        return items.stream().map(item -> response(item, byItem.get(item.getId()))).toList();
    }

    @Transactional
    public BranchMenuOverrideResponse update(
            UUID branchId, UUID menuItemId, BranchMenuOverrideRequest request) {
        Branch branch = branches.requireAccessible(branchId);
        if (request.price() == null && request.available() == null) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "At least one of price or available must be provided.");
        }
        MenuItem item = requireItem(branch, menuItemId);
        BranchMenuItemOverride override = overrides
                .findByBranchIdAndMenuItemIdIn(branchId, List.of(menuItemId))
                .stream().findFirst().orElseGet(() -> {
                    BranchMenuItemOverride created = new BranchMenuItemOverride();
                    created.setBranchId(branchId);
                    created.setMenuItemId(menuItemId);
                    return created;
                });
        if (request.price() != null) override.setPrice(request.price());
        if (request.available() != null) override.setAvailable(request.available());
        return response(item, overrides.save(override));
    }

    @Transactional
    public void reset(UUID branchId, UUID menuItemId) {
        Branch branch = branches.requireAccessible(branchId);
        requireItem(branch, menuItemId);
        overrides.findByBranchIdAndMenuItemIdIn(branchId, List.of(menuItemId))
                .forEach(overrides::delete);
    }

    private MenuItem requireItem(Branch branch, UUID menuItemId) {
        return menuItems.findByIdAndRestaurantId(menuItemId, branch.getRestaurantId())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Menu item not found."));
    }

    private BranchMenuOverrideResponse response(
            MenuItem item, BranchMenuItemOverride override) {
        return new BranchMenuOverrideResponse(
                item.getId(), item.getCategoryId(), item.getName(),
                item.getPrice(), item.isAvailable(),
                override == null ? null : override.getPrice(),
                override == null ? null : override.getAvailable(),
                override != null && override.getPrice() != null
                        ? override.getPrice() : item.getPrice(),
                override != null && override.getAvailable() != null
                        ? override.getAvailable() : item.isAvailable());
    }
}
