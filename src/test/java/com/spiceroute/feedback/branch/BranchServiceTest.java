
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
import com.spiceroute.feedback.subscription.SubscriptionLimitService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BranchServiceTest {

    @Mock
    private BranchRepository branches;

    @Mock
    private ManagerBranchRepository managerBranches;

    @Mock
    private DiningTableRepository tables;

    @Mock
    private RestaurantRepository restaurants;

    @Mock
        private SubscriptionLimitService subscriptionLimits;

    @InjectMocks
    private BranchService service;

    private UUID restaurantA;
    private UUID restaurantB;
    private UUID userId;
    private UUID branchId;

    @BeforeEach
    void setUp() {
        restaurantA = UUID.randomUUID();
        restaurantB = UUID.randomUUID();
        userId = UUID.randomUUID();
        branchId = UUID.randomUUID();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void authenticate(Role role, UUID restaurantId) {
        AuthPrincipal principal = new AuthPrincipal(
                userId,
                "test@example.com",
                role,
                restaurantId
        );

        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        principal,
                        null,
                        List.of()
                );

        SecurityContextHolder.getContext()
                .setAuthentication(authentication);
    }

    private Branch branch(String name) {
        Branch branch = new Branch();
        branch.setRestaurantId(restaurantA);
        branch.setName(name);
        branch.setAddress("Test address");
        return branch;
    }

    @Test
    void superAdminCanListAllBranches() {
        authenticate(Role.SUPER_ADMIN, null);

        Branch first = branch("Branch A");
        Branch second = branch("Branch B");

        when(branches.findAllByOrderByNameAsc())
                .thenReturn(List.of(first, second));

        List<BranchResponse> result = service.list();

        assertEquals(2, result.size());
        assertEquals("Branch A", result.get(0).name());
        assertEquals("Branch B", result.get(1).name());

        verify(branches).findAllByOrderByNameAsc();
        verifyNoInteractions(managerBranches);
    }

    @Test
    void ownerCanOnlyListOwnRestaurantBranches() {
        authenticate(Role.OWNER, restaurantA);

        when(branches.findByRestaurantIdOrderByNameAsc(restaurantA))
                .thenReturn(List.of(branch("Branch A")));

        List<BranchResponse> result = service.list();

        assertEquals(1, result.size());

        verify(branches)
                .findByRestaurantIdOrderByNameAsc(restaurantA);

        verify(branches, never()).findAllByOrderByNameAsc();
    }

    @Test
    void managerCanOnlyListAssignedBranches() {
        authenticate(Role.MANAGER, restaurantA);

        UUID assignedBranchId = UUID.randomUUID();

        when(managerBranches.findByUserId(userId))
                .thenReturn(List.of(
                        new ManagerBranch(userId, assignedBranchId)
                ));

        when(branches.findByRestaurantIdAndIdInOrderByNameAsc(
                restaurantA,
                List.of(assignedBranchId)
        )).thenReturn(List.of(branch("Assigned Branch")));

        List<BranchResponse> result = service.list();

        assertEquals(1, result.size());
        assertEquals("Assigned Branch", result.get(0).name());

        verify(branches)
                .findByRestaurantIdAndIdInOrderByNameAsc(
                        restaurantA,
                        List.of(assignedBranchId)
                );

        verify(branches, never()).findAllByOrderByNameAsc();
    }

    @Test
    void superAdminCanCreateBranchForActiveRestaurant() {
        authenticate(Role.SUPER_ADMIN, null);

        Restaurant restaurant = mock(Restaurant.class);

        when(restaurants.findById(restaurantA))
                .thenReturn(Optional.of(restaurant));

        when(restaurant.getStatus())
                .thenReturn(RestaurantStatus.ACTIVE);

        when(branches.save(any(Branch.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        BranchRequest request = new BranchRequest(
                "New Branch",
                "Dhaka",
                null,
                restaurantA
        );

        BranchResponse result = service.create(request);

        assertEquals("New Branch", result.name());

        verify(branches).save(argThat(saved ->
                restaurantA.equals(saved.getRestaurantId())
                        && "New Branch".equals(saved.getName())
        ));
    }

    @Test
    void superAdminCannotCreateBranchForSuspendedRestaurant() {
        authenticate(Role.SUPER_ADMIN, null);

        Restaurant restaurant = mock(Restaurant.class);

        when(restaurants.findById(restaurantA))
                .thenReturn(Optional.of(restaurant));

        when(restaurant.getStatus())
                .thenReturn(RestaurantStatus.SUSPENDED);

        BranchRequest request = new BranchRequest(
                "New Branch",
                "Dhaka",
                null,
                restaurantA
        );

        assertThrows(
                ApiException.class,
                () -> service.create(request)
        );

        verify(branches, never()).save(any(Branch.class));
    }

    @Test
    void ownerCannotChooseAnotherRestaurantWhenCreatingBranch() {
        authenticate(Role.OWNER, restaurantA);

        when(branches.save(any(Branch.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        BranchRequest request = new BranchRequest(
                "Owner Branch",
                "Dhaka",
                null,
                restaurantB
        );

        service.create(request);

        verify(branches).save(argThat(saved ->
                restaurantA.equals(saved.getRestaurantId())
        ));

        verifyNoInteractions(restaurants);
    }

    @Test
    void ownerCannotUpdateAnotherRestaurantsBranch() {
        authenticate(Role.OWNER, restaurantA);

        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.empty());

        BranchRequest request = new BranchRequest(
                "Modified Branch",
                "Dhaka",
                null,
                restaurantB
        );

        assertThrows(
                ApiException.class,
                () -> service.update(branchId, request)
        );

        verify(branches, never()).save(any(Branch.class));
    }

    @Test
void managerCannotAccessBranchOutsideOwnRestaurantEvenIfAssigned() {
    authenticate(Role.MANAGER, restaurantA);

    Branch foreignBranch = new Branch();
    foreignBranch.setRestaurantId(restaurantB);
    foreignBranch.setName("Foreign Branch");

    when(branches.findByIdAndRestaurantId(branchId, restaurantA))
            .thenReturn(Optional.empty());

    assertThrows(
            ApiException.class,
            () -> service.requireAccessible(branchId)
    );

    verify(managerBranches, never())
            .existsByUserIdAndBranchId(userId, branchId);
}

    @Test
void superAdminCanDeactivateBranchWithoutActiveTables() {
    authenticate(Role.SUPER_ADMIN, null);

    // Mock the branch so we can provide its ID.
    Branch targetBranch = mock(Branch.class);

    when(targetBranch.getId()).thenReturn(branchId);

    when(branches.findById(branchId))
            .thenReturn(Optional.of(targetBranch));

    when(tables.countByBranchIdAndActiveTrue(branchId))
            .thenReturn(0L);

    service.delete(branchId);

    verify(branches).findById(branchId);
    verify(tables).countByBranchIdAndActiveTrue(branchId);
    verify(targetBranch).setActive(false);
}


    @Test
    void ownerBranchCreationChecksSubscriptionQuota() {
        authenticate(Role.OWNER, restaurantA);

        when(branches.save(any(Branch.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service.create(new BranchRequest(
                "New Branch", "Dhaka", null, null));

        verify(subscriptionLimits).requireCanAddBranch(restaurantA);
        verify(branches).save(any(Branch.class));
    }

    @Test
    void rejectedBranchCreationDoesNotSaveBranch() {
        authenticate(Role.OWNER, restaurantA);

        doThrow(new ApiException(
                HttpStatus.CONFLICT, "Branch limit reached"))
                .when(subscriptionLimits).requireCanAddBranch(restaurantA);

        assertThrows(ApiException.class, () -> service.create(
                new BranchRequest("New Branch", "Dhaka", null, null)));

        verify(subscriptionLimits).requireCanAddBranch(restaurantA);
        verify(branches, never()).save(any(Branch.class));
    }

    @Test
    void rejectedBranchReactivationKeepsBranchInactive() {
        authenticate(Role.OWNER, restaurantA);

        Branch inactiveBranch = branch("Inactive Branch");
        inactiveBranch.setActive(false);

        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.of(inactiveBranch));

        doThrow(new ApiException(
                HttpStatus.CONFLICT, "Branch limit reached"))
                .when(subscriptionLimits).requireCanAddBranch(restaurantA);

        BranchRequest request = new BranchRequest(
                "Inactive Branch", "Dhaka", true, null);

        assertThrows(ApiException.class,
                () -> service.update(branchId, request));

        assertFalse(inactiveBranch.isActive());
        verify(subscriptionLimits).requireCanAddBranch(restaurantA);
    }


    @Test
    void managerCanAccessAssignedActiveBranch() {
        authenticate(Role.MANAGER, restaurantA);

        Branch activeBranch = branch("Active Branch");

        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.of(activeBranch));

        when(managerBranches.existsByUserIdAndBranchId(userId, branchId))
                .thenReturn(true);

        Branch result = service.requireAccessible(branchId);

        assertSame(activeBranch, result);
        verify(managerBranches).existsByUserIdAndBranchId(userId, branchId);
    }

    @Test
    void managerCannotAccessAssignedInactiveBranch() {
        authenticate(Role.MANAGER, restaurantA);

        Branch inactiveBranch = branch("Inactive Branch");
        inactiveBranch.setActive(false);

        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.of(inactiveBranch));

        assertThrows(
                ApiException.class,
                () -> service.requireAccessible(branchId)
        );

        verify(managerBranches, never())
                .existsByUserIdAndBranchId(userId, branchId);
    }

    @Test
    void superAdminCannotAccessInactiveBranchForOperationalActions() {
        authenticate(Role.SUPER_ADMIN, null);

        Branch inactiveBranch = branch("Inactive Branch");
        inactiveBranch.setActive(false);

        when(branches.findById(branchId))
                .thenReturn(Optional.of(inactiveBranch));

        assertThrows(
                ApiException.class,
                () -> service.requireAccessible(branchId)
        );

        verify(branches).findById(branchId);
        verifyNoInteractions(managerBranches);
    }



    @Test
    void ownerCanAccessInactiveBranchForReporting() {
        authenticate(Role.OWNER, restaurantA);

        Branch inactiveBranch = branch("Inactive Branch");
        inactiveBranch.setActive(false);

        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.of(inactiveBranch));

        Branch result = service.requireAccessibleForReporting(branchId);

        assertSame(inactiveBranch, result);
        assertFalse(result.isActive());

        verify(branches).findByIdAndRestaurantId(branchId, restaurantA);
        verifyNoInteractions(managerBranches);
    }

    @Test
    void managerCanAccessAssignedInactiveBranchForReporting() {
        authenticate(Role.MANAGER, restaurantA);

        Branch inactiveBranch = branch("Inactive Branch");
        inactiveBranch.setActive(false);

        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.of(inactiveBranch));

        when(managerBranches.existsByUserIdAndBranchId(userId, branchId))
                .thenReturn(true);

        Branch result = service.requireAccessibleForReporting(branchId);

        assertSame(inactiveBranch, result);
        assertFalse(result.isActive());

        verify(managerBranches).existsByUserIdAndBranchId(userId, branchId);
    }

    @Test
    void managerCannotAccessUnassignedInactiveBranchForReporting() {
        authenticate(Role.MANAGER, restaurantA);

        Branch inactiveBranch = branch("Inactive Branch");
        inactiveBranch.setActive(false);

        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.of(inactiveBranch));

        when(managerBranches.existsByUserIdAndBranchId(userId, branchId))
                .thenReturn(false);

        assertThrows(
                ApiException.class,
                () -> service.requireAccessibleForReporting(branchId)
        );

        verify(managerBranches).existsByUserIdAndBranchId(userId, branchId);
    }

    @Test
    void managerCannotAccessForeignBranchForReportingEvenIfAssigned() {
        authenticate(Role.MANAGER, restaurantA);

        // Tenant-scoped lookup must reject the foreign branch first.
        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.empty());

        assertThrows(
                ApiException.class,
                () -> service.requireAccessibleForReporting(branchId)
        );

        verify(branches).findByIdAndRestaurantId(branchId, restaurantA);
        verify(managerBranches, never())
                .existsByUserIdAndBranchId(userId, branchId);
    }

    @Test
    void waiterCanAccessAssignedInactiveBranchForReporting() {
        authenticate(Role.WAITER, restaurantA);
        Branch inactiveBranch = branch("Inactive Branch");
        inactiveBranch.setActive(false);
        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.of(inactiveBranch));
        when(managerBranches.existsByUserIdAndBranchId(userId, branchId))
                .thenReturn(true);

        assertSame(inactiveBranch, service.requireAccessibleForReporting(branchId));
        verify(managerBranches).existsByUserIdAndBranchId(userId, branchId);
    }

    @Test
    void kitchenStaffCanAccessAssignedInactiveBranchForReporting() {
        authenticate(Role.KITCHEN_STAFF, restaurantA);
        Branch inactiveBranch = branch("Inactive Branch");
        inactiveBranch.setActive(false);
        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.of(inactiveBranch));
        when(managerBranches.existsByUserIdAndBranchId(userId, branchId))
                .thenReturn(true);

        assertSame(inactiveBranch, service.requireAccessibleForReporting(branchId));
        verify(managerBranches).existsByUserIdAndBranchId(userId, branchId);
    }

    @Test
    void waiterCannotAccessUnassignedBranchForReporting() {
        assertStaffCannotAccessUnassignedBranchForReporting(Role.WAITER);
    }

    @Test
    void kitchenStaffCannotAccessUnassignedBranchForReporting() {
        assertStaffCannotAccessUnassignedBranchForReporting(Role.KITCHEN_STAFF);
    }

    private void assertStaffCannotAccessUnassignedBranchForReporting(Role role) {
        authenticate(role, restaurantA);
        Branch target = branch("Unassigned Branch");
        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.of(target));
        when(managerBranches.existsByUserIdAndBranchId(userId, branchId))
                .thenReturn(false);

        assertThrows(ApiException.class,
                () -> service.requireAccessibleForReporting(branchId));
        verify(managerBranches).existsByUserIdAndBranchId(userId, branchId);
    }

    @Test
    void waiterCannotAccessForeignBranchForReportingEvenIfAssignmentLookupWouldPass() {
        authenticate(Role.WAITER, restaurantA);
        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.empty());

        assertThrows(ApiException.class,
                () -> service.requireAccessibleForReporting(branchId));
        verify(managerBranches, never())
                .existsByUserIdAndBranchId(userId, branchId);
    }

    @Test
    void kitchenStaffCannotAccessForeignBranchForReportingEvenIfAssignmentLookupWouldPass() {
        authenticate(Role.KITCHEN_STAFF, restaurantA);
        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.empty());

        assertThrows(ApiException.class,
                () -> service.requireAccessibleForReporting(branchId));
        verify(managerBranches, never())
                .existsByUserIdAndBranchId(userId, branchId);
    }

    @Test
    void waiterCanAccessAssignedActiveBranchForOperations() {
        authenticate(Role.WAITER, restaurantA);
        Branch activeBranch = branch("Assigned Branch");
        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.of(activeBranch));
        when(managerBranches.existsByUserIdAndBranchId(userId, branchId))
                .thenReturn(true);

        assertSame(activeBranch, service.requireAccessible(branchId));
        verify(managerBranches).existsByUserIdAndBranchId(userId, branchId);
    }

    @Test
    void kitchenStaffCanAccessAssignedActiveBranchForOperations() {
        authenticate(Role.KITCHEN_STAFF, restaurantA);
        Branch activeBranch = branch("Assigned Branch");
        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.of(activeBranch));
        when(managerBranches.existsByUserIdAndBranchId(userId, branchId))
                .thenReturn(true);

        assertSame(activeBranch, service.requireAccessible(branchId));
        verify(managerBranches).existsByUserIdAndBranchId(userId, branchId);
    }

    @Test
    void waiterCannotAccessUnassignedBranchForOperations() {
        authenticate(Role.WAITER, restaurantA);
        Branch activeBranch = branch("Unassigned Branch");
        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.of(activeBranch));
        when(managerBranches.existsByUserIdAndBranchId(userId, branchId))
                .thenReturn(false);

        assertThrows(ApiException.class, () -> service.requireAccessible(branchId));
        verify(managerBranches).existsByUserIdAndBranchId(userId, branchId);
    }

    @Test
    void kitchenStaffCannotAccessUnassignedBranchForOperations() {
        authenticate(Role.KITCHEN_STAFF, restaurantA);
        Branch activeBranch = branch("Unassigned Branch");
        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.of(activeBranch));
        when(managerBranches.existsByUserIdAndBranchId(userId, branchId))
                .thenReturn(false);

        assertThrows(ApiException.class, () -> service.requireAccessible(branchId));
        verify(managerBranches).existsByUserIdAndBranchId(userId, branchId);
    }

    @Test
    void waiterCannotAccessForeignBranchForOperations() {
        authenticate(Role.WAITER, restaurantA);
        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.empty());

        assertThrows(ApiException.class, () -> service.requireAccessible(branchId));
        verify(managerBranches, never()).existsByUserIdAndBranchId(userId, branchId);
    }

    @Test
    void kitchenStaffCannotAccessForeignBranchForOperations() {
        authenticate(Role.KITCHEN_STAFF, restaurantA);
        when(branches.findByIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(Optional.empty());

        assertThrows(ApiException.class, () -> service.requireAccessible(branchId));
        verify(managerBranches, never()).existsByUserIdAndBranchId(userId, branchId);
    }

}
