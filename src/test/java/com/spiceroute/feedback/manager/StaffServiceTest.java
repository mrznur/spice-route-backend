package com.spiceroute.feedback.manager;

import com.spiceroute.feedback.auth.RefreshTokenRepository;
import com.spiceroute.feedback.auth.UserRepository;
import com.spiceroute.feedback.branch.BranchRepository;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.domain.User;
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
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class StaffServiceTest {

    @Mock private UserRepository users;
    @Mock private BranchRepository branches;
    @Mock private ManagerBranchRepository assignments;
    @Mock private RefreshTokenRepository refreshTokens;
    @Mock private PasswordEncoder encoder;

    @InjectMocks private StaffService service;

    private UUID restaurantId;
    private UUID userId;

    @BeforeEach
    void setUp() {
        restaurantId = UUID.randomUUID();
        userId = UUID.randomUUID();
        AuthPrincipal principal = new AuthPrincipal(
                userId, "owner@example.com", Role.OWNER, restaurantId);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, List.of()));
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void ownerCreatedStaffMustChangeTemporaryPassword() {
        UUID branchId = UUID.randomUUID();
        Branch branch = new Branch();
        org.springframework.test.util.ReflectionTestUtils.setField(branch, "id", branchId);
        branch.setName("Main Branch");
        branch.setRestaurantId(restaurantId);
        branch.setActive(true);

        StaffRequest request = new StaffRequest(
                "Kitchen Staff", "kitchen@example.com", "temporary123",
                StaffRequest.RoleType.KITCHEN_STAFF, List.of(branchId));

        when(users.existsByEmail("kitchen@example.com")).thenReturn(false);
        when(branches.countByRestaurantIdAndIdInAndActiveTrue(
                restaurantId, java.util.Set.of(branchId))).thenReturn(1L);
        when(encoder.encode("temporary123")).thenReturn("encoded-temporary");
        when(users.save(any(User.class))).thenAnswer(invocation -> {
            User created = invocation.getArgument(0);
            org.springframework.test.util.ReflectionTestUtils.setField(created, "id", userId);
            return created;
        });
        when(branches.findByRestaurantIdAndIdInOrderByNameAsc(
                restaurantId, java.util.Set.of(branchId))).thenReturn(List.of(branch));

        StaffResponse response = service.create(request);

        assertEquals("KITCHEN_STAFF", response.role());
        verify(users).save(argThat(created ->
                created.getRole() == Role.KITCHEN_STAFF
                        && created.isMustChangePassword()
                        && "encoded-temporary".equals(created.getPasswordHash())
        ));
        verify(assignments).saveAll(anyList());
    }

    @Test
    void createRejectsBranchNotOwnedByCurrentRestaurant() {
        UUID foreignBranchId = UUID.randomUUID();
        StaffRequest request = new StaffRequest(
                "Kitchen Staff", "kitchen@example.com", "secure-pass-123",
                StaffRequest.RoleType.KITCHEN_STAFF, List.of(foreignBranchId));

        when(users.existsByEmail("kitchen@example.com")).thenReturn(false);
        when(branches.countByRestaurantIdAndIdInAndActiveTrue(
                restaurantId, java.util.Set.of(foreignBranchId))).thenReturn(0L);

        ApiException exception = assertThrows(ApiException.class,
                () -> service.create(request));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        verify(branches).countByRestaurantIdAndIdInAndActiveTrue(
                restaurantId, java.util.Set.of(foreignBranchId));
        verify(users, never()).save(any(User.class));
        verifyNoInteractions(assignments);
    }

    @Test
    void updateCannotFindStaffFromAnotherRestaurant() {
        UUID foreignStaffId = UUID.randomUUID();
        StaffRequest request = new StaffRequest(
                "Updated Staff", "staff@example.com", "secure-pass-123",
                StaffRequest.RoleType.WAITER, List.of(UUID.randomUUID()));

        when(users.findByIdAndRestaurantIdAndRole(
                foreignStaffId, restaurantId, Role.WAITER)).thenReturn(Optional.empty());
        when(users.findByIdAndRestaurantIdAndRole(
                foreignStaffId, restaurantId, Role.KITCHEN_STAFF)).thenReturn(Optional.empty());

        ApiException exception = assertThrows(ApiException.class,
                () -> service.update(foreignStaffId, request));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatus());
        verifyNoInteractions(branches, assignments, refreshTokens, encoder);
    }

    @Test
    void deactivateCannotFindStaffFromAnotherRestaurant() {
        UUID foreignStaffId = UUID.randomUUID();

        when(users.findByIdAndRestaurantIdAndRole(
                foreignStaffId, restaurantId, Role.WAITER)).thenReturn(Optional.empty());
        when(users.findByIdAndRestaurantIdAndRole(
                foreignStaffId, restaurantId, Role.KITCHEN_STAFF)).thenReturn(Optional.empty());

        ApiException exception = assertThrows(ApiException.class,
                () -> service.deactivate(foreignStaffId));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatus());
        verifyNoInteractions(assignments, refreshTokens);
    }


    @Test
    void updateRejectsEmailChangeBeforeMutatingStaffOrAssignments() {
        UUID staffId = UUID.randomUUID();
        User staff = new User();
        staff.setName("Original Name");
        staff.setEmail("original@example.com");
        staff.setPasswordHash("existing-hash");
        staff.setRole(Role.WAITER);
        staff.setRestaurantId(restaurantId);

        StaffRequest request = new StaffRequest(
                "Changed Name", "different@example.com", "secure-pass-123",
                StaffRequest.RoleType.KITCHEN_STAFF, List.of(UUID.randomUUID()));

        when(users.findByIdAndRestaurantIdAndRole(
                staffId, restaurantId, Role.WAITER)).thenReturn(Optional.of(staff));

        ApiException exception = assertThrows(ApiException.class,
                () -> service.update(staffId, request));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatus());
        assertEquals("Original Name", staff.getName());
        assertEquals("original@example.com", staff.getEmail());
        assertEquals(Role.WAITER, staff.getRole());
        assertEquals("existing-hash", staff.getPasswordHash());
        verifyNoInteractions(branches, assignments, refreshTokens, encoder);
    }

    @Test
    void deactivateDisablesStaffAndRevokesAssignmentsAndRefreshTokens() {
        UUID staffId = UUID.randomUUID();
        User staff = new User();
        staff.setName("Waiter");
        staff.setEmail("waiter@example.com");
        staff.setRole(Role.WAITER);
        staff.setRestaurantId(restaurantId);

        when(users.findByIdAndRestaurantIdAndRole(
                staffId, restaurantId, Role.WAITER)).thenReturn(Optional.of(staff));

        service.deactivate(staffId);

        assertFalse(staff.isActive());
        verify(assignments).deleteAllForUser(staffId);
        verify(refreshTokens).revokeAllForUser(staffId);
    }
}
