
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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ManagerServiceTest {

    @Mock
    private UserRepository users;

    @Mock
    private BranchRepository branches;

    @Mock
    private ManagerBranchRepository managerBranches;

    @Mock
    private RefreshTokenRepository refreshTokenRepo;

    @Mock
    private RestaurantRepository restaurants;

    @Mock
    private PasswordEncoder encoder;

    @Mock
    private SubscriptionLimitService subscriptionLimits;

    @InjectMocks
    private ManagerService service;

    private UUID ownerRestaurantId;
    private UUID otherRestaurantId;
    private UUID managerId;
    private UUID branchId;

    @BeforeEach
    void setUp() {
        ownerRestaurantId = UUID.randomUUID();
        otherRestaurantId = UUID.randomUUID();
        managerId = UUID.randomUUID();
        branchId = UUID.randomUUID();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void authenticate(Role role, UUID restaurantId) {
        AuthPrincipal principal = new AuthPrincipal(
                UUID.randomUUID(),
                "test@example.com",
                role,
                restaurantId
        );

        var authentication = new UsernamePasswordAuthenticationToken(
                principal, null, List.of()
        );

        SecurityContextHolder.getContext()
                .setAuthentication(authentication);
    }

    private User manager(UUID restaurantId) {
        User user = new User();
        ReflectionTestUtils.setField(user, "id", managerId);
        user.setName("Test Manager");
        user.setEmail("manager@example.com");
        user.setPasswordHash("old-hash");
        user.setRole(Role.MANAGER);
        user.setRestaurantId(restaurantId);
        return user;
    }

    private Restaurant restaurant(UUID id, RestaurantStatus status) {
        Restaurant restaurant = new Restaurant();
        ReflectionTestUtils.setField(restaurant, "id", id);
        restaurant.setStatus(status);
        return restaurant;
    }

    private Branch branch(UUID id, UUID restaurantId, String name) {
        Branch branch = new Branch();
        ReflectionTestUtils.setField(branch, "id", id);
        branch.setRestaurantId(restaurantId);
        branch.setName(name);
        branch.setActive(true);
        return branch;
    }

    private boolean allAssignmentsBelongTo(
            Iterable<ManagerBranch> assignments,
            UUID userId) {

        for (ManagerBranch assignment : assignments) {
            if (!userId.equals(assignment.getUserId())) {
                return false;
            }
        }

        return true;
    }

    @Test
    void superAdminCanListManagersAcrossRestaurants() {
        authenticate(Role.SUPER_ADMIN, null);

        User manager = manager(otherRestaurantId);

        when(users.findAllByRoleOrderByNameAsc(Role.MANAGER))
                .thenReturn(List.of(manager));

        when(managerBranches.findByUserIdIn(List.of(managerId)))
                .thenReturn(List.of());

        List<ManagerResponse> result = service.list();

        assertEquals(1, result.size());
        assertEquals(managerId, result.get(0).id());

        verify(users).findAllByRoleOrderByNameAsc(Role.MANAGER);
        verify(users, never())
                .findByRestaurantIdAndRoleOrderByNameAsc(any(), any());
    }

    @Test
    void ownerCanListOnlyManagersFromOwnRestaurant() {
        authenticate(Role.OWNER, ownerRestaurantId);

        User manager = manager(ownerRestaurantId);

        when(users.findByRestaurantIdAndRoleOrderByNameAsc(
                ownerRestaurantId, Role.MANAGER))
                .thenReturn(List.of(manager));

        when(managerBranches.findByUserIdIn(List.of(managerId)))
                .thenReturn(List.of());

        List<ManagerResponse> result = service.list();

        assertEquals(1, result.size());

        verify(users).findByRestaurantIdAndRoleOrderByNameAsc(
                ownerRestaurantId, Role.MANAGER);

        verify(users, never()).findAllByRoleOrderByNameAsc(any());
    }

    @Test
    void superAdminCanCreateManagerForActiveRestaurant() {
        authenticate(Role.SUPER_ADMIN, null);

        Restaurant restaurant = restaurant(
                otherRestaurantId, RestaurantStatus.ACTIVE);

        when(restaurants.findById(otherRestaurantId))
                .thenReturn(Optional.of(restaurant));

        when(users.existsByEmail("manager@example.com"))
                .thenReturn(false);

        when(encoder.encode("password123"))
                .thenReturn("encoded-password");

        when(users.save(any(User.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CreateManagerRequest request = new CreateManagerRequest(
                "Test Manager",
                "manager@example.com",
                "password123",
                List.of(),
                otherRestaurantId
        );

        ManagerResponse response = service.create(request);

        assertEquals("Test Manager", response.name());

        verify(users).save(argThat(user ->
                user.getRole() == Role.MANAGER
                        && otherRestaurantId.equals(user.getRestaurantId())
                        && "encoded-password".equals(user.getPasswordHash())
                        && user.isMustChangePassword()
        ));

        verify(subscriptionLimits)
                .requireCanAddManager(otherRestaurantId);
    }

    @Test
    void creatingManagerSavesAndReturnsSelectedBranches() {
        authenticate(Role.SUPER_ADMIN, null);

        UUID firstBranchId = UUID.randomUUID();
        UUID secondBranchId = UUID.randomUUID();

        Branch firstBranch = branch(
                firstBranchId, otherRestaurantId, "Gulshan");

        Branch secondBranch = branch(
                secondBranchId, otherRestaurantId, "Banani");

        Restaurant restaurant = restaurant(
                otherRestaurantId, RestaurantStatus.ACTIVE);

        when(restaurants.findById(otherRestaurantId))
                .thenReturn(Optional.of(restaurant));

        when(users.existsByEmail("manager@example.com"))
                .thenReturn(false);

        when(encoder.encode("password123"))
                .thenReturn("encoded-password");

        when(branches.countByRestaurantIdAndIdInAndActiveTrue(
                eq(otherRestaurantId),
                anySet()))
                .thenReturn(2L);

        when(users.save(any(User.class)))
                .thenAnswer(invocation -> {
                    User user = invocation.getArgument(0);
                    ReflectionTestUtils.setField(user, "id", managerId);
                    return user;
                });

        when(branches.findByRestaurantIdAndIdInOrderByNameAsc(
                eq(otherRestaurantId),
                anySet()))
                .thenReturn(List.of(secondBranch, firstBranch));

        CreateManagerRequest request = new CreateManagerRequest(
                "Test Manager",
                "manager@example.com",
                "password123",
                List.of(firstBranchId, secondBranchId),
                otherRestaurantId
        );

        ManagerResponse response = service.create(request);

        assertEquals(managerId, response.id());
        assertEquals(2, response.branches().size());

        assertEquals(
                Set.of(firstBranchId, secondBranchId),
                response.branches().stream()
                        .map(ManagerResponse.BranchInfo::id)
                        .collect(java.util.stream.Collectors.toSet())
        );

        assertEquals(
                List.of("Banani", "Gulshan"),
                response.branches().stream()
                        .map(ManagerResponse.BranchInfo::name)
                        .toList()
        );

        verify(managerBranches).saveAll(argThat(assignments -> {
            Set<UUID> assignedIds = new HashSet<>();

            assignments.forEach(assignment ->
                    assignedIds.add(assignment.getBranchId()));

            return assignedIds.equals(Set.of(firstBranchId, secondBranchId))
                    && allAssignmentsBelongTo(assignments, managerId);
        }));
    }

    @Test
    void superAdminCannotCreateManagerForSuspendedRestaurant() {
        authenticate(Role.SUPER_ADMIN, null);

        Restaurant restaurant = restaurant(
                otherRestaurantId, RestaurantStatus.SUSPENDED);

        when(restaurants.findById(otherRestaurantId))
                .thenReturn(Optional.of(restaurant));

        CreateManagerRequest request = new CreateManagerRequest(
                "Test Manager",
                "manager@example.com",
                "password123",
                List.of(),
                otherRestaurantId
        );

        assertThrows(ApiException.class,
                () -> service.create(request));

        verify(users, never()).save(any(User.class));
    }

    @Test
    void ownerCannotChooseAnotherRestaurantWhenCreatingManager() {
        authenticate(Role.OWNER, ownerRestaurantId);

        when(users.existsByEmail("manager@example.com"))
                .thenReturn(false);

        when(encoder.encode("password123"))
                .thenReturn("encoded-password");

        when(users.save(any(User.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        CreateManagerRequest request = new CreateManagerRequest(
                "Test Manager",
                "manager@example.com",
                "password123",
                List.of(),
                otherRestaurantId
        );

        service.create(request);

        verify(users).save(argThat(user ->
                ownerRestaurantId.equals(user.getRestaurantId())
        ));

        verify(restaurants, never()).findById(any());
    }

    @Test
    void superAdminCannotAssignBranchFromAnotherRestaurant() {
        authenticate(Role.SUPER_ADMIN, null);

        Restaurant restaurant = restaurant(
                otherRestaurantId, RestaurantStatus.ACTIVE);

        when(restaurants.findById(otherRestaurantId))
                .thenReturn(Optional.of(restaurant));

        when(users.existsByEmail("manager@example.com"))
                .thenReturn(false);

        when(branches.countByRestaurantIdAndIdInAndActiveTrue(
                otherRestaurantId, Set.of(branchId)))
                .thenReturn(0L);

        CreateManagerRequest request = new CreateManagerRequest(
                "Test Manager",
                "manager@example.com",
                "password123",
                List.of(branchId),
                otherRestaurantId
        );

        assertThrows(ApiException.class,
                () -> service.create(request));

        verify(users, never()).save(any(User.class));
    }

    @Test
    void superAdminCannotAssignInactiveBranchToManager() {
        authenticate(Role.SUPER_ADMIN, null);

        Restaurant restaurant = restaurant(
                otherRestaurantId, RestaurantStatus.ACTIVE);

        when(restaurants.findById(otherRestaurantId))
                .thenReturn(Optional.of(restaurant));

        when(users.existsByEmail("manager@example.com"))
                .thenReturn(false);

        when(branches.countByRestaurantIdAndIdInAndActiveTrue(
                otherRestaurantId, Set.of(branchId)))
                .thenReturn(0L);

        CreateManagerRequest request = new CreateManagerRequest(
                "Test Manager",
                "manager@example.com",
                "password123",
                List.of(branchId),
                otherRestaurantId
        );

        assertThrows(ApiException.class,
                () -> service.create(request));

        verify(users, never()).save(any(User.class));
    }

    @Test
    void ownerCannotUpdateManagerFromAnotherRestaurant() {
        authenticate(Role.OWNER, ownerRestaurantId);

        when(users.findByIdAndRestaurantIdAndRole(
                managerId, ownerRestaurantId, Role.MANAGER))
                .thenReturn(Optional.empty());

        UpdateManagerRequest request = new UpdateManagerRequest(
                "Updated Manager",
                true,
                List.of()
        );

        assertThrows(ApiException.class,
                () -> service.update(managerId, request));
    }

    @Test
    void superAdminCanUpdateManagerAcrossRestaurants() {
        authenticate(Role.SUPER_ADMIN, null);

        User manager = manager(otherRestaurantId);

        when(users.findByIdAndRole(managerId, Role.MANAGER))
                .thenReturn(Optional.of(manager));

        UpdateManagerRequest request = new UpdateManagerRequest(
                "Updated Manager",
                false,
                List.of()
        );

        ManagerResponse response = service.update(managerId, request);

        assertEquals("Updated Manager", response.name());
        assertFalse(response.active());
        assertEquals(otherRestaurantId, manager.getRestaurantId());

        verify(managerBranches).deleteAllForUser(managerId);
    }

    @Test
    void updatingManagerReplacesOldBranchAssignments() {
        authenticate(Role.SUPER_ADMIN, null);

        UUID newBranchId = UUID.randomUUID();

        User manager = manager(otherRestaurantId);

        Branch newBranch = branch(
                newBranchId, otherRestaurantId, "Gulshan");

        when(users.findByIdAndRole(managerId, Role.MANAGER))
                .thenReturn(Optional.of(manager));

        when(branches.countByRestaurantIdAndIdInAndActiveTrue(
                eq(otherRestaurantId),
                anySet()))
                .thenReturn(1L);

        when(branches.findByRestaurantIdAndIdInOrderByNameAsc(
                eq(otherRestaurantId),
                anySet()))
                .thenReturn(List.of(newBranch));

        UpdateManagerRequest request = new UpdateManagerRequest(
                "Updated Manager",
                true,
                List.of(newBranchId)
        );

        ManagerResponse response = service.update(managerId, request);

        assertEquals(1, response.branches().size());
        assertEquals(newBranchId, response.branches().get(0).id());
        assertEquals("Gulshan", response.branches().get(0).name());

        verify(managerBranches).deleteAllForUser(managerId);

        verify(managerBranches).saveAll(argThat(assignments -> {
            Set<UUID> assignedIds = new HashSet<>();

            assignments.forEach(assignment ->
                    assignedIds.add(assignment.getBranchId()));

            return assignedIds.equals(Set.of(newBranchId))
                    && allAssignmentsBelongTo(assignments, managerId);
        }));
    }

    @Test
    void superAdminCanResetManagerPasswordAcrossRestaurants() {
        authenticate(Role.SUPER_ADMIN, null);

        User manager = manager(otherRestaurantId);

        when(users.findByIdAndRole(managerId, Role.MANAGER))
                .thenReturn(Optional.of(manager));

        when(encoder.encode("newpassword123"))
                .thenReturn("new-encoded-password");

        service.resetPassword(
                managerId,
                new ResetPasswordRequest("newpassword123")
        );

        assertEquals("new-encoded-password", manager.getPasswordHash());

        verify(refreshTokenRepo).revokeAllForUser(managerId);
    }

    @Test
    void superAdminCanDeactivateManagerAcrossRestaurants() {
        authenticate(Role.SUPER_ADMIN, null);

        User manager = manager(otherRestaurantId);

        when(users.findByIdAndRole(managerId, Role.MANAGER))
                .thenReturn(Optional.of(manager));

        service.delete(managerId);

        assertFalse(manager.isActive());

        verify(managerBranches).deleteAllForUser(managerId);
    }
    @Test
     void reactivatingInactiveManagerChecksSubscriptionLimit() {
     authenticate(Role.OWNER, ownerRestaurantId);

     User manager = manager(ownerRestaurantId);
     manager.setActive(false);

     when(users.findByIdAndRestaurantIdAndRole(
            managerId, ownerRestaurantId, Role.MANAGER))
            .thenReturn(Optional.of(manager));

     UpdateManagerRequest request = new UpdateManagerRequest(
            "Reactivated Manager",
            true,
            List.of()
    );

    service.update(managerId, request);

    assertTrue(manager.isActive());

    verify(subscriptionLimits)
            .requireCanAddManager(ownerRestaurantId);
  }


    @Test
    void rejectedManagerCreationDoesNotSaveManager() {
        authenticate(Role.OWNER, ownerRestaurantId);

        doThrow(new ApiException(
                HttpStatus.CONFLICT,
                "Manager limit reached"
        )).when(subscriptionLimits).requireCanAddManager(ownerRestaurantId);

        CreateManagerRequest request = new CreateManagerRequest(
                "Test Manager",
                "manager@example.com",
                "password123",
                List.of(),
                null
        );

        assertThrows(ApiException.class, () -> service.create(request));

        verify(subscriptionLimits).requireCanAddManager(ownerRestaurantId);
        verify(users, never()).save(any(User.class));
        verifyNoInteractions(encoder);
    }

    @Test
    void rejectedManagerReactivationKeepsManagerInactive() {
        authenticate(Role.OWNER, ownerRestaurantId);

        User manager = manager(ownerRestaurantId);
        manager.setActive(false);

        when(users.findByIdAndRestaurantIdAndRole(
                managerId, ownerRestaurantId, Role.MANAGER))
                .thenReturn(Optional.of(manager));

        doThrow(new ApiException(
                HttpStatus.CONFLICT,
                "Manager limit reached"
        )).when(subscriptionLimits).requireCanAddManager(ownerRestaurantId);

        UpdateManagerRequest request = new UpdateManagerRequest(
                "Reactivated Manager",
                true,
                List.of()
        );

        assertThrows(ApiException.class, () -> service.update(managerId, request));

        assertFalse(manager.isActive());

        verify(subscriptionLimits).requireCanAddManager(ownerRestaurantId);
        verify(managerBranches, never()).deleteAllForUser(managerId);
        verify(managerBranches, never()).saveAll(any());
    }

}
