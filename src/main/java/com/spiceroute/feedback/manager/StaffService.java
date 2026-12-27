package com.spiceroute.feedback.manager;

import com.spiceroute.feedback.auth.RefreshTokenRepository;
import com.spiceroute.feedback.auth.UserRepository;
import com.spiceroute.feedback.branch.BranchRepository;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.*;
import com.spiceroute.feedback.manager.ManagerBranchRepository;
import com.spiceroute.feedback.security.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;
import java.util.stream.Collectors;

@Service
public class StaffService {
    private final UserRepository users;
    private final BranchRepository branches;
    private final ManagerBranchRepository assignments;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder encoder;

    public StaffService(UserRepository users, BranchRepository branches,
            ManagerBranchRepository assignments, RefreshTokenRepository refreshTokens,
            PasswordEncoder encoder) {
        this.users = users;
        this.branches = branches;
        this.assignments = assignments;
        this.refreshTokens = refreshTokens;
        this.encoder = encoder;
    }

    @Transactional(readOnly = true)
    public List<StaffResponse> list() {
        UUID restaurantId = CurrentUser.restaurantId();
        List<User> staff = new ArrayList<>();
        staff.addAll(users.findByRestaurantIdAndRoleOrderByNameAsc(restaurantId, Role.WAITER));
        staff.addAll(users.findByRestaurantIdAndRoleOrderByNameAsc(restaurantId, Role.KITCHEN_STAFF));
        if (staff.isEmpty()) return List.of();

        Map<UUID, List<UUID>> branchIds = assignments.findByUserIdIn(
                staff.stream().map(User::getId).toList()).stream()
                .collect(Collectors.groupingBy(ManagerBranch::getUserId,
                        Collectors.mapping(ManagerBranch::getBranchId, Collectors.toList())));
        Set<UUID> allIds = branchIds.values().stream().flatMap(List::stream).collect(Collectors.toSet());
        Map<UUID, Branch> byId = allIds.isEmpty() ? Map.of() : branches.findAllById(allIds)
                .stream().collect(Collectors.toMap(Branch::getId, b -> b));

        return staff.stream().map(user -> StaffResponse.from(user,
                branchIds.getOrDefault(user.getId(), List.of()).stream()
                        .map(byId::get).filter(Objects::nonNull)
                        .filter(b -> restaurantId.equals(b.getRestaurantId())).toList())).toList();
    }

    @Transactional
    public StaffResponse create(StaffRequest request) {
        UUID restaurantId = CurrentUser.restaurantId();
        String email = request.email().trim().toLowerCase(Locale.ROOT);
        if (users.existsByEmail(email)) {
            throw new ApiException(HttpStatus.CONFLICT, "Email already registered");
        }
        Set<UUID> branchIds = validateBranches(restaurantId, request.branchIds());
        User user = new User();
        user.setName(request.name().trim());
        user.setEmail(email);
        user.setPasswordHash(encoder.encode(request.password()));
        user.setMustChangePassword(true);
        user.setRole(toRole(request.role()));
        user.setRestaurantId(restaurantId);
        user = users.save(user);
        assign(user.getId(), branchIds);
        return StaffResponse.from(user, loadBranches(restaurantId, branchIds));
    }

    @Transactional
    public StaffResponse update(UUID id, StaffRequest request) {
        User user = findStaff(id);
        UUID restaurantId = CurrentUser.restaurantId();
        if (!user.getEmail().equalsIgnoreCase(request.email().trim())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Staff email cannot be changed");
        }
        Set<UUID> branchIds = validateBranches(restaurantId, request.branchIds());
        user.setName(request.name().trim());
        user.setRole(toRole(request.role()));
        user.setPasswordHash(encoder.encode(request.password()));
        user.setMustChangePassword(true);
        assignments.deleteAllForUser(user.getId());
        assign(user.getId(), branchIds);
        refreshTokens.revokeAllForUser(user.getId());
        return StaffResponse.from(user, loadBranches(restaurantId, branchIds));
    }

    @Transactional
    public void deactivate(UUID id) {
        User user = findStaff(id);
        user.setActive(false);
        assignments.deleteAllForUser(user.getId());
        refreshTokens.revokeAllForUser(user.getId());
    }

    private User findStaff(UUID id) {
        UUID restaurantId = CurrentUser.restaurantId();
        return users.findByIdAndRestaurantIdAndRole(id, restaurantId, Role.WAITER)
                .or(() -> users.findByIdAndRestaurantIdAndRole(id, restaurantId, Role.KITCHEN_STAFF))
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Staff member not found"));
    }

    private Role toRole(StaffRequest.RoleType role) {
        return role == StaffRequest.RoleType.WAITER ? Role.WAITER : Role.KITCHEN_STAFF;
    }

    private Set<UUID> validateBranches(UUID restaurantId, List<UUID> ids) {
        Set<UUID> result = new LinkedHashSet<>(ids == null ? List.of() : ids);
        if (result.isEmpty() || branches.countByRestaurantIdAndIdInAndActiveTrue(restaurantId, result) != result.size()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Select at least one active branch belonging to your restaurant");
        }
        return result;
    }

    private void assign(UUID userId, Set<UUID> branchIds) {
        assignments.saveAll(branchIds.stream().map(id -> new ManagerBranch(userId, id)).toList());
    }

    private List<Branch> loadBranches(UUID restaurantId, Set<UUID> ids) {
        return branches.findByRestaurantIdAndIdInOrderByNameAsc(restaurantId, ids);
    }
}
