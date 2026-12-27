
package com.spiceroute.feedback.branch;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.ManagerBranch;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.branch.BranchRepository;
import com.spiceroute.feedback.table.DiningTableRepository;
import com.spiceroute.feedback.manager.ManagerBranchRepository;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import com.spiceroute.feedback.security.AuthPrincipal;
import com.spiceroute.feedback.security.CurrentUser;
import com.spiceroute.feedback.subscription.SubscriptionLimitService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class BranchService {

    private final BranchRepository branches;
    private final ManagerBranchRepository managerBranches;
    private final DiningTableRepository tables;
    private final RestaurantRepository restaurants;
    private final SubscriptionLimitService subscriptionLimits;

    public BranchService(
            BranchRepository branches,
            ManagerBranchRepository managerBranches,
            DiningTableRepository tables,
            RestaurantRepository restaurants,
            SubscriptionLimitService subscriptionLimits
    ) {
        this.branches = branches;
        this.managerBranches = managerBranches;
        this.tables = tables;
        this.restaurants = restaurants;
        this.subscriptionLimits = subscriptionLimits;
    }

    @Transactional(readOnly = true)
    public List<BranchResponse> list() {
        AuthPrincipal me = CurrentUser.get();

        if (me.role() == Role.SUPER_ADMIN) {
            return branches.findAllByOrderByNameAsc()
                    .stream()
                    .map(BranchResponse::from)
                    .toList();
        }

        UUID restaurantId = CurrentUser.restaurantId();
        List<Branch> result;

        if (me.role() == Role.MANAGER || me.role() == Role.WAITER || me.role() == Role.KITCHEN_STAFF) {
            List<UUID> ids = managerBranches.findByUserId(me.userId())
                    .stream()
                    .map(ManagerBranch::getBranchId)
                    .toList();

            result = ids.isEmpty() ? List.of()
                    : branches.findByRestaurantIdAndIdInOrderByNameAsc(
                            restaurantId, ids);
        } else {
            result = branches.findByRestaurantIdOrderByNameAsc(restaurantId);
        }

        if (me.role() == Role.WAITER || me.role() == Role.KITCHEN_STAFF) {
            result = result.stream().filter(Branch::isActive).toList();
        }

        return result.stream().map(BranchResponse::from).toList();
    }

    /**
     * SUPER_ADMIN can access any existing active branch.
     * OWNER is restricted to active branches in their restaurant.
     * MANAGER, WAITER and KITCHEN_STAFF are restricted to assigned active branches.
     */
    @Transactional(readOnly = true)
    public Branch requireAccessible(UUID branchId) {
        AuthPrincipal me = CurrentUser.get();

        Branch branch;

        if (me.role() == Role.SUPER_ADMIN) {
            branch = branches.findById(branchId)
                    .orElseThrow(BranchService::notFound);
        } else {
            branch = branches.findByIdAndRestaurantId(
                            branchId, CurrentUser.restaurantId())
                    .orElseThrow(BranchService::notFound);
        }

        if (!branch.isActive()) {
            throw notFound();
        }

        if ((me.role() == Role.MANAGER || me.role() == Role.WAITER || me.role() == Role.KITCHEN_STAFF)
                && !managerBranches.existsByUserIdAndBranchId(
                        me.userId(), branchId)) {
            throw notFound();
        }

        return branch;
    }

    @Transactional
    public BranchResponse create(BranchRequest req) {
        AuthPrincipal me = CurrentUser.get();
        UUID restaurantId;

        if (me.role() == Role.SUPER_ADMIN) {
            restaurantId = req.restaurantId();

            if (restaurantId == null) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "Restaurant ID is required for SUPER_ADMIN"
                );
            }

            Restaurant restaurant = restaurants.findById(restaurantId)
                    .orElseThrow(() -> new ApiException(
                            HttpStatus.NOT_FOUND,
                            "Restaurant not found"
                    ));

            if (restaurant.getStatus() != RestaurantStatus.ACTIVE) {
                throw new ApiException(
                        HttpStatus.CONFLICT,
                        "Cannot create a branch for a suspended restaurant"
                );
            }
        } else {
            restaurantId = CurrentUser.restaurantId();
        }

        subscriptionLimits.requireCanAddBranch(restaurantId);

        Branch branch = new Branch();
        branch.setRestaurantId(restaurantId);
        branch.setName(req.name().trim());
        branch.setAddress(req.address() == null ? null : req.address().trim());
        if (req.orderTimerEnabled() != null) {
            branch.setOrderTimerEnabled(req.orderTimerEnabled());
        }
        if (req.orderTimerCustomerVisible() != null) {
            branch.setOrderTimerCustomerVisible(req.orderTimerCustomerVisible());
        }
        if (req.defaultPreparationMinutes() != null) {
            branch.setDefaultPreparationMinutes(req.defaultPreparationMinutes());
        }

        return BranchResponse.from(branches.save(branch));
    }

    @Transactional
    public BranchResponse update(UUID id, BranchRequest req) {
        Branch branch = branches.findByIdAndRestaurantId(
                        id, CurrentUser.restaurantId())
                .orElseThrow(BranchService::notFound);

        if (!branch.isActive()
                && Boolean.TRUE.equals(req.active())) {
            subscriptionLimits.requireCanAddBranch(branch.getRestaurantId());
        }

        branch.setName(req.name().trim());
        branch.setAddress(req.address() == null ? null : req.address().trim());

        if (req.active() != null) {
            branch.setActive(req.active());
        }
        if (req.orderTimerEnabled() != null) {
            branch.setOrderTimerEnabled(req.orderTimerEnabled());
        }
        if (req.orderTimerCustomerVisible() != null) {
            branch.setOrderTimerCustomerVisible(req.orderTimerCustomerVisible());
        }
        if (req.defaultPreparationMinutes() != null) {
            branch.setDefaultPreparationMinutes(req.defaultPreparationMinutes());
        }

        return BranchResponse.from(branch);
    }

    @Transactional
    public void delete(UUID id) {
        AuthPrincipal me = CurrentUser.get();

        Branch branch;

        if (me.role() == Role.SUPER_ADMIN) {
            branch = branches.findById(id)
                    .orElseThrow(BranchService::notFound);
        } else {
            branch = branches.findByIdAndRestaurantId(
                            id, CurrentUser.restaurantId())
                    .orElseThrow(BranchService::notFound);
        }

        long activeTables = tables.countByBranchIdAndActiveTrue(branch.getId());

        if (activeTables > 0) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Branch has " + activeTables
                            + " active table(s). Deactivate all tables before deactivating the branch."
            );
        }

        branch.setActive(false);
    }

    /**
     * Allows historical reporting for existing branches, including inactive ones.
     * SUPER_ADMIN can access any existing branch.
     * OWNER is restricted to their restaurant.
     * MANAGER, WAITER and KITCHEN_STAFF are restricted to assigned branches in their restaurant.
     */
    @Transactional(readOnly = true)
    public Branch requireAccessibleForReporting(UUID branchId) {
        AuthPrincipal me = CurrentUser.get();

        Branch branch;

        if (me.role() == Role.SUPER_ADMIN) {
            branch = branches.findById(branchId)
                    .orElseThrow(BranchService::notFound);
        } else {
            branch = branches.findByIdAndRestaurantId(
                            branchId, CurrentUser.restaurantId())
                    .orElseThrow(BranchService::notFound);
        }

        // Unlike operational access, historical reporting allows inactive branches.
        if ((me.role() == Role.MANAGER
                || me.role() == Role.WAITER
                || me.role() == Role.KITCHEN_STAFF)
                && !managerBranches.existsByUserIdAndBranchId(
                        me.userId(), branchId)) {
            throw notFound();
        }

        return branch;
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "Branch not found");
    }
}
