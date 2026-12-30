package com.spiceroute.feedback.feedback.analytics;

import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.DiningTable;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.ManagerBranch;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.table.DiningTableRepository;
import com.spiceroute.feedback.manager.ManagerBranchRepository;
import com.spiceroute.feedback.security.AuthPrincipal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AnalyticsServiceTest {

    @Mock
    private AnalyticsRepository repository;

    @Mock
    private BranchService branchService;

    @Mock
    private DiningTableRepository tables;

    @Mock
    private ManagerBranchRepository managerBranches;

    private AnalyticsService service;

    private UUID restaurantA;
    private UUID restaurantB;
    private UUID userId;
    private UUID branchA;
    private UUID branchB;
    private UUID tableId;

    @BeforeEach
    void setUp() {
        service = new AnalyticsService(
                repository,
                branchService,
                tables,
                managerBranches,
                "Asia/Dhaka"
        );

        restaurantA = UUID.randomUUID();
        restaurantB = UUID.randomUUID();
        userId = UUID.randomUUID();
        branchA = UUID.randomUUID();
        branchB = UUID.randomUUID();
        tableId = UUID.randomUUID();
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void authenticate(Role role, UUID restaurantId) {
        AuthPrincipal principal = new AuthPrincipal(
                userId,
                "analytics-test@example.com",
                role,
                restaurantId
        );

        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        principal,
                        null,
                        List.of()
                )
        );
    }

    @Test
    void oneSidedFromDateIsBoundedAtToday() {
        authenticate(Role.OWNER, restaurantA);
        java.time.LocalDate from = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Dhaka")).minusDays(10);

        service.summary(null, null, null, null, from, null);

        ArgumentCaptor<AnalyticsFilter> captor = ArgumentCaptor.forClass(AnalyticsFilter.class);
        verify(repository).summary(captor.capture());
        assertEquals(from.atStartOfDay(java.time.ZoneId.of("Asia/Dhaka")).toInstant(),
                captor.getValue().from());
        assertEquals(java.time.LocalDate.now(java.time.ZoneId.of("Asia/Dhaka")).plusDays(1)
                        .atStartOfDay(java.time.ZoneId.of("Asia/Dhaka")).toInstant(),
                captor.getValue().toExclusive());
    }

    @Test
    void oneSidedToDateGetsMaximumSupportedLookback() {
        authenticate(Role.OWNER, restaurantA);
        java.time.LocalDate to = java.time.LocalDate.of(2026, 12, 30);

        service.summary(null, null, null, null, null, to);

        ArgumentCaptor<AnalyticsFilter> captor = ArgumentCaptor.forClass(AnalyticsFilter.class);
        verify(repository).summary(captor.capture());
        assertEquals(to.minusDays(731).atStartOfDay(java.time.ZoneId.of("Asia/Dhaka")).toInstant(),
                captor.getValue().from());
        assertEquals(to.plusDays(1).atStartOfDay(java.time.ZoneId.of("Asia/Dhaka")).toInstant(),
                captor.getValue().toExclusive());
    }

    @Test
    void oneSidedFromDateInFutureIsRejected() {
        authenticate(Role.OWNER, restaurantA);
        java.time.LocalDate future = java.time.LocalDate.now(java.time.ZoneId.of("Asia/Dhaka")).plusDays(1);

        assertThrows(ApiException.class,
                () -> service.summary(null, null, null, null, future, null));
        verify(repository, never()).summary(any());
    }

    @Test
    void ownerSummaryUsesOnlyOwnRestaurant() {
        authenticate(Role.OWNER, restaurantA);

        service.summary(null, null, null, null, null, null);

        ArgumentCaptor<AnalyticsFilter> captor =
                ArgumentCaptor.forClass(AnalyticsFilter.class);

        verify(repository).summary(captor.capture());

        AnalyticsFilter filter = captor.getValue();

        assertEquals(restaurantA, filter.restaurantId());
        assertFalse(filter.platformWide());
        assertNull(filter.scope());
    }

    @Test
    void managerSummaryUsesOnlyAssignedBranches() {
        authenticate(Role.MANAGER, restaurantA);

        when(managerBranches.findByUserId(userId))
                .thenReturn(List.of(
                        new ManagerBranch(userId, branchA),
                        new ManagerBranch(userId, branchB)
                ));

        service.summary(null, null, null, null, null, null);

        ArgumentCaptor<AnalyticsFilter> captor =
                ArgumentCaptor.forClass(AnalyticsFilter.class);

        verify(repository).summary(captor.capture());

        AnalyticsFilter filter = captor.getValue();

        assertEquals(restaurantA, filter.restaurantId());
        assertFalse(filter.platformWide());
        assertEquals(Set.of(branchA, branchB), filter.scope());
    }

    @Test
    void managerWithNoAssignedBranchesGetsEmptyScope() {
        authenticate(Role.MANAGER, restaurantA);

        when(managerBranches.findByUserId(userId))
                .thenReturn(List.of());

        service.summary(null, null, null, null, null, null);

        ArgumentCaptor<AnalyticsFilter> captor =
                ArgumentCaptor.forClass(AnalyticsFilter.class);

        verify(repository).summary(captor.capture());

        AnalyticsFilter filter = captor.getValue();

        assertEquals(restaurantA, filter.restaurantId());
        assertNotNull(filter.scope());
        assertTrue(filter.scope().isEmpty());
    }

    @Test
    void superAdminGetsExplicitPlatformWideScope() {
        authenticate(Role.SUPER_ADMIN, null);

        service.summary(null, null, null, null, null, null);

        ArgumentCaptor<AnalyticsFilter> captor =
                ArgumentCaptor.forClass(AnalyticsFilter.class);

        verify(repository).summary(captor.capture());

        AnalyticsFilter filter = captor.getValue();

        assertNull(filter.restaurantId());
        assertTrue(filter.platformWide());
        assertNull(filter.scope());
    }

    @Test
    void managerCannotRequestUnassignedBranch() {
        authenticate(Role.MANAGER, restaurantA);

        when(managerBranches.findByUserId(userId))
                .thenReturn(List.of(
                        new ManagerBranch(userId, branchA)
                ));

        doThrow(new ApiException(
                HttpStatus.NOT_FOUND,
                "Branch not found"
        )).when(branchService).requireAccessibleForReporting(branchB);

        assertThrows(
                ApiException.class,
                () -> service.summary(
                        branchB, null, null, null, null, null
                )
        );

        verify(repository, never()).summary(any());
    }

    @Test
    void ownerCannotRequestAnotherRestaurantsBranch() {
        authenticate(Role.OWNER, restaurantA);

        doThrow(new ApiException(
                HttpStatus.NOT_FOUND,
                "Branch not found"
        )).when(branchService).requireAccessibleForReporting(branchB);

        assertThrows(
                ApiException.class,
                () -> service.summary(
                        branchB, null, null, null, null, null
                )
        );

        verify(repository, never()).summary(any());
    }

    @Test
    void ownerTableLookupIsTenantScoped() {
        authenticate(Role.OWNER, restaurantA);

        DiningTable table = new DiningTable();
        table.setRestaurantId(restaurantA);
        table.setBranchId(branchA);

        when(tables.findByIdAndRestaurantId(tableId, restaurantA))
                .thenReturn(Optional.of(table));

        service.summary(null, tableId, null, null, null, null);

        verify(tables).findByIdAndRestaurantId(tableId, restaurantA);
        verify(tables, never()).findById(tableId);

        verify(branchService).requireAccessibleForReporting(branchA);
    }

    @Test
    void ownerCannotUseTableFromAnotherRestaurant() {
        authenticate(Role.OWNER, restaurantA);

        when(tables.findByIdAndRestaurantId(tableId, restaurantA))
                .thenReturn(Optional.empty());

        assertThrows(
                ApiException.class,
                () -> service.summary(
                        null, tableId, null, null, null, null
                )
        );

        verify(repository, never()).summary(any());
        verify(branchService, never()).requireAccessibleForReporting(any());
    }

    @Test
    void superAdminCanLookUpTableWithoutTenantRestriction() {
        authenticate(Role.SUPER_ADMIN, null);

        DiningTable table = new DiningTable();
        table.setRestaurantId(restaurantB);
        table.setBranchId(branchB);

        when(tables.findById(tableId))
                .thenReturn(Optional.of(table));

        service.summary(null, tableId, null, null, null, null);

        verify(tables).findById(tableId);
        verify(tables, never())
                .findByIdAndRestaurantId(any(), any());

        verify(branchService).requireAccessibleForReporting(branchB);
    }

    @Test
    void ownerCanQueryAnalyticsForInactiveBranch() {
        authenticate(Role.OWNER, restaurantA);

        Branch inactiveBranch = new Branch();
        inactiveBranch.setActive(false);

        when(branchService.requireAccessibleForReporting(branchA))
                .thenReturn(inactiveBranch);

        service.summary(branchA, null, null, null, null, null);

        verify(branchService).requireAccessibleForReporting(branchA);

        ArgumentCaptor<AnalyticsFilter> captor =
                ArgumentCaptor.forClass(AnalyticsFilter.class);

        verify(repository).summary(captor.capture());

        assertEquals(branchA, captor.getValue().branchId());
        assertEquals(restaurantA, captor.getValue().restaurantId());
    }
}
