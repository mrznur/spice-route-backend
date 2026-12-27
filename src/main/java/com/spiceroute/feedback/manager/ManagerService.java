
package com.spiceroute.feedback.manager;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.ManagerBranch;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.branch.BranchRepository;
import com.spiceroute.feedback.manager.ManagerBranchRepository;
import com.spiceroute.feedback.auth.RefreshTokenRepository;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import com.spiceroute.feedback.auth.UserRepository;
import com.spiceroute.feedback.security.AuthPrincipal;
import com.spiceroute.feedback.security.CurrentUser;
import com.spiceroute.feedback.subscription.SubscriptionLimitService;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ManagerService {

    private final UserRepository users;
    private final BranchRepository branches;
    private final ManagerBranchRepository managerBranches;
    private final RefreshTokenRepository refreshTokenRepo;
    private final RestaurantRepository restaurants;
    private final PasswordEncoder encoder;
    private final SubscriptionLimitService subscriptionLimits;

    public ManagerService(
            UserRepository users,
            BranchRepository branches,
            ManagerBranchRepository managerBranches,
            RefreshTokenRepository refreshTokenRepo,
            RestaurantRepository restaurants,
            PasswordEncoder encoder,
            SubscriptionLimitService subscriptionLimits) {

        this.users = users;
        this.branches = branches;
        this.managerBranches = managerBranches;
        this.refreshTokenRepo = refreshTokenRepo;
        this.restaurants = restaurants;
        this.encoder = encoder;
        this.subscriptionLimits = subscriptionLimits;
    }

    @Transactional(readOnly = true)
    public List<ManagerResponse> list() {
        AuthPrincipal principal = CurrentUser.get();
        List<User> managers;

        if (principal.role() == Role.SUPER_ADMIN) {
            managers = users.findAllByRoleOrderByNameAsc(Role.MANAGER);
        } else if (principal.role() == Role.OWNER) {
            managers = users.findByRestaurantIdAndRoleOrderByNameAsc(
                    CurrentUser.restaurantId(), Role.MANAGER);
        } else {
            throw forbidden();
        }

        if (managers.isEmpty()) return List.of();

        Map<UUID, List<UUID>> assignmentsByUser = managerBranches
                .findByUserIdIn(managers.stream().map(User::getId).toList())
                .stream()
                .collect(Collectors.groupingBy(
                        ManagerBranch::getUserId,
                        Collectors.mapping(
                                ManagerBranch::getBranchId,
                                Collectors.toList()
                        )
                ));

        Set<UUID> allBranchIds = assignmentsByUser.values().stream()
                .flatMap(List::stream)
                .collect(Collectors.toSet());

        Map<UUID, Branch> branchById = allBranchIds.isEmpty()
                ? Map.of()
                : branches.findAllById(allBranchIds).stream()
                    .collect(Collectors.toMap(Branch::getId, branch -> branch));

        return managers.stream().map(manager -> {
            List<ManagerResponse.BranchInfo> branchInfos =
                    assignmentsByUser.getOrDefault(manager.getId(), List.of())
                            .stream()
                            .map(branchById::get)
                            .filter(branch -> branch != null
                                    && manager.getRestaurantId() != null
                                    && manager.getRestaurantId().equals(
                                            branch.getRestaurantId()))
                            .map(ManagerResponse.BranchInfo::from)
                            .toList();

            return ManagerResponse.from(manager, branchInfos);
        }).toList();
    }

    @Transactional
    public ManagerResponse create(CreateManagerRequest req) {
        AuthPrincipal principal = CurrentUser.get();
        UUID restaurantId = restaurantIdForCreate(principal, req);

        subscriptionLimits.requireCanAddManager(restaurantId);

        String email = req.email().trim().toLowerCase(Locale.ROOT);

        if (users.existsByEmail(email)) {
            throw new ApiException(
                    HttpStatus.CONFLICT,
                    "Email already registered"
            );
        }

        Set<UUID> branchIds = validBranchIds(restaurantId, req.branchIds());

        User manager = new User();
        manager.setName(req.name().trim());
        manager.setEmail(email);
        manager.setPasswordHash(encoder.encode(req.password()));
        manager.setMustChangePassword(true);
        manager.setRole(Role.MANAGER);
        manager.setRestaurantId(restaurantId);
        manager = users.save(manager);

        assign(manager.getId(), branchIds);

        List<ManagerResponse.BranchInfo> branchInfos =
                getBranchInfos(restaurantId, branchIds);

        return ManagerResponse.from(manager, branchInfos);
    }

    @Transactional
    public ManagerResponse update(UUID id, UpdateManagerRequest req) {
        User manager = findManagerForCurrentUser(id);
        UUID restaurantId = manager.getRestaurantId();
        Set<UUID> branchIds = validBranchIds(restaurantId, req.branchIds());

        manager.setName(req.name().trim());

        // Reactivating a manager consumes an active manager slot.
        if (Boolean.TRUE.equals(req.active()) && !manager.isActive()) {
            subscriptionLimits.requireCanAddManager(restaurantId);
        }

        if (req.active() != null) {
            manager.setActive(req.active());
        }

        managerBranches.deleteAllForUser(manager.getId());
        assign(manager.getId(), branchIds);

        List<ManagerResponse.BranchInfo> branchInfos =
                getBranchInfos(restaurantId, branchIds);

        return ManagerResponse.from(manager, branchInfos);
    }

    @Transactional
    public void resetPassword(UUID id, ResetPasswordRequest req) {
        User manager = findManagerForCurrentUser(id);
        manager.setPasswordHash(encoder.encode(req.newPassword()));
        manager.setMustChangePassword(true);
        refreshTokenRepo.revokeAllForUser(manager.getId());
    }

    @Transactional
    public void delete(UUID id) {
        User manager = findManagerForCurrentUser(id);
        manager.setActive(false);
        managerBranches.deleteAllForUser(manager.getId());
    }

    private UUID restaurantIdForCreate(
            AuthPrincipal principal,
            CreateManagerRequest req) {

        if (principal.role() == Role.OWNER) {
            return CurrentUser.restaurantId();
        }

        if (principal.role() == Role.SUPER_ADMIN) {
            if (req.restaurantId() == null) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "Restaurant ID is required"
                );
            }

            Restaurant restaurant = restaurants.findById(req.restaurantId())
                    .orElseThrow(() -> new ApiException(
                            HttpStatus.NOT_FOUND,
                            "Restaurant not found"
                    ));

            if (restaurant.getStatus() != RestaurantStatus.ACTIVE) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "Cannot create a manager for an inactive restaurant"
                );
            }

            return restaurant.getId();
        }

        throw forbidden();
    }

    private User findManagerForCurrentUser(UUID id) {
        AuthPrincipal principal = CurrentUser.get();

        if (principal.role() == Role.SUPER_ADMIN) {
            return users.findByIdAndRole(id, Role.MANAGER)
                    .orElseThrow(() -> new ApiException(
                            HttpStatus.NOT_FOUND,
                            "Manager not found"
                    ));
        }

        if (principal.role() == Role.OWNER) {
            return users.findByIdAndRestaurantIdAndRole(
                    id,
                    CurrentUser.restaurantId(),
                    Role.MANAGER
            ).orElseThrow(() -> new ApiException(
                    HttpStatus.NOT_FOUND,
                    "Manager not found"
            ));
        }

        throw forbidden();
    }

    private Set<UUID> validBranchIds(UUID restaurantId, List<UUID> ids) {
        Set<UUID> set = new LinkedHashSet<>(
                ids == null ? List.of() : ids
        );

        if (!set.isEmpty()
                && branches.countByRestaurantIdAndIdInAndActiveTrue(
                        restaurantId, set) != set.size()) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "One or more branches are inactive or do not belong to the manager's restaurant"
            );
        }

        return set;
    }

    private void assign(UUID userId, Set<UUID> branchIds) {
        if (branchIds == null || branchIds.isEmpty()) {
            return;
        }

        List<ManagerBranch> assignments = branchIds.stream()
                .map(branchId -> new ManagerBranch(userId, branchId))
                .toList();

        managerBranches.saveAll(assignments);
    }

    private List<ManagerResponse.BranchInfo> getBranchInfos(
            UUID restaurantId,
            Set<UUID> branchIds) {

        if (branchIds == null || branchIds.isEmpty()) {
            return List.of();
        }

        return branches.findByRestaurantIdAndIdInOrderByNameAsc(
                        restaurantId,
                        branchIds
                )
                .stream()
                .map(ManagerResponse.BranchInfo::from)
                .toList();
    }

    private ApiException forbidden() {
        return new ApiException(
                HttpStatus.FORBIDDEN,
                "You are not allowed to perform this action"
        );
    }
}
