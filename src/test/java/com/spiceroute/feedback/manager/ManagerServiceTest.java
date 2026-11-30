
package com.spiceroute.feedback.manager;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.RestaurantStatus;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.repository.BranchRepository;
import com.spiceroute.feedback.repository.ManagerBranchRepository;
import com.spiceroute.feedback.repository.RefreshTokenRepository;
import com.spiceroute.feedback.repository.RestaurantRepository;
import com.spiceroute.feedback.repository.UserRepository;
import com.spiceroute.feedback.security.AuthPrincipal;
import com.spiceroute.feedback.security.CurrentUser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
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
                .findByRestaurantIdAndRoleOrderByNameAsc(
                        any(), any());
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

        verify(users, never())
                .findAllByRoleOrderByNameAsc(any());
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
        ));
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
                otherRestaurantId, java.util.Set.of(branchId)))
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
            otherRestaurantId, java.util.Set.of(branchId)))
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
}
