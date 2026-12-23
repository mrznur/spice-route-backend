package com.spiceroute.feedback.admin;

import com.spiceroute.feedback.branch.BranchRepository;
import com.spiceroute.feedback.branch.BranchRequest;
import com.spiceroute.feedback.branch.BranchResponse;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import com.spiceroute.feedback.subscription.SubscriptionLimitService;
import com.spiceroute.feedback.table.DiningTableRepository;
import org.springframework.http.HttpStatus;

import java.util.List;
import java.util.UUID;

/**
 * Handles branch-management operations initiated by platform administrators.
 * Transaction boundaries remain on the public AdminService entry points.
 */
final class AdminBranchManagementService {

    private final RestaurantRepository restaurants;
    private final BranchRepository branches;
    private final DiningTableRepository tables;
    private final SubscriptionLimitService subscriptionLimits;

    AdminBranchManagementService(
            RestaurantRepository restaurants,
            BranchRepository branches,
            DiningTableRepository tables,
            SubscriptionLimitService subscriptionLimits
    ) {
        this.restaurants = restaurants;
        this.branches = branches;
        this.tables = tables;
        this.subscriptionLimits = subscriptionLimits;
    }

    List<BranchResponse> listBranches(UUID restaurantId) {
        requireRestaurant(restaurantId);

        return branches.findByRestaurantIdOrderByNameAsc(restaurantId)
                .stream()
                .map(BranchResponse::from)
                .toList();
    }

    BranchResponse createBranch(UUID restaurantId, BranchRequest req) {
        Restaurant restaurant = requireRestaurant(restaurantId);

        if (restaurant.getStatus() != RestaurantStatus.ACTIVE) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Cannot create a branch for a suspended restaurant"
            );
        }

        subscriptionLimits.requireCanAddBranch(restaurantId);

        Branch branch = new Branch();
        branch.setRestaurantId(restaurantId);
        branch.setName(req.name().trim());
        branch.setAddress(
                req.address() == null ? null : req.address().trim()
        );

        return BranchResponse.from(branches.save(branch));
    }

    void deactivateBranch(UUID restaurantId, UUID branchId) {
        Branch branch = branches.findByIdAndRestaurantId(
                        branchId, restaurantId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "Branch not found"));

        long activeTables =
                tables.countByBranchIdAndActiveTrue(branch.getId());

        if (activeTables > 0) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Branch has " + activeTables
                            + " active table(s). Deactivate all tables first."
            );
        }

        branch.setActive(false);
    }

    private Restaurant requireRestaurant(UUID restaurantId) {
        return restaurants.findById(restaurantId)
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND, "Restaurant not found"));
    }
}
