
package com.spiceroute.feedback.qr;

import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.DiningTable;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.repository.DiningTableRepository;
import com.spiceroute.feedback.repository.RestaurantRepository;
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
class QrDownloadServiceTest {

    @Mock
    private DiningTableRepository tables;

    @Mock
    private RestaurantRepository restaurants;

    @Mock
    private BranchService branchService;

    @Mock
    private QrService qr;
    @Mock
private SubscriptionLimitService subscriptionLimits;

    @InjectMocks
    private QrDownloadService service;

    private UUID restaurantA;
    private UUID restaurantB;
    private UUID userId;
    private UUID branchId;
    private UUID tableId;

    @BeforeEach
    void setUp() {
        restaurantA = UUID.randomUUID();
        restaurantB = UUID.randomUUID();
        userId = UUID.randomUUID();
        branchId = UUID.randomUUID();
        tableId = UUID.randomUUID();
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

    @Test
    void ownerCannotDownloadAnotherRestaurantsTableQr() {
        authenticate(Role.OWNER, restaurantA);

        when(tables.findByIdAndRestaurantId(tableId, restaurantA))
                .thenReturn(Optional.empty());

        assertThrows(
                ApiException.class,
                () -> service.tablePng(tableId)
        );

        verify(tables).findByIdAndRestaurantId(tableId, restaurantA);
        verifyNoInteractions(branchService, qr);
    }

    @Test
    void managerCannotDownloadTableFromUnassignedBranch() {
        authenticate(Role.MANAGER, restaurantA);

        DiningTable table = mock(DiningTable.class);

        when(tables.findByIdAndRestaurantId(tableId, restaurantA))
                .thenReturn(Optional.of(table));

        when(table.getBranchId()).thenReturn(branchId);

        when(branchService.requireAccessible(branchId))
                .thenThrow(new ApiException(
                        HttpStatus.NOT_FOUND,
                        "Branch not found"
                ));

        assertThrows(
                ApiException.class,
                () -> service.tablePng(tableId)
        );

        verify(tables).findByIdAndRestaurantId(tableId, restaurantA);
        verify(branchService).requireAccessible(branchId);
        verifyNoInteractions(qr);
    }

    @Test
    void superAdminCanDownloadTableQrAcrossRestaurants() {
        authenticate(Role.SUPER_ADMIN, null);

        DiningTable table = mock(DiningTable.class);
        Branch branch = mock(Branch.class);

        byte[] expectedPng = new byte[]{1, 2, 3};

        when(tables.findById(tableId))
                .thenReturn(Optional.of(table));

        when(table.getBranchId()).thenReturn(branchId);
        when(table.getLabel()).thenReturn("Table 1");
        when(table.getQrToken()).thenReturn("test-token");

        when(branchService.requireAccessible(branchId))
                .thenReturn(branch);

        when(branch.getName()).thenReturn("Main Branch");

        when(qr.png("test-token", 800))
                .thenReturn(expectedPng);

        QrDownloadService.Download result = service.tablePng(tableId);

        assertEquals("qr-main-branch-table-1.png", result.filename());
        assertArrayEquals(expectedPng, result.bytes());

        verify(tables).findById(tableId);
        verify(tables, never())
                .findByIdAndRestaurantId(any(), any());
        verify(branchService).requireAccessible(branchId);
        verify(qr).png("test-token", 800);
    }

    @Test
    void managerCannotDownloadPdfForUnassignedBranch() {
        authenticate(Role.MANAGER, restaurantA);

        when(branchService.requireAccessible(branchId))
                .thenThrow(new ApiException(
                        HttpStatus.NOT_FOUND,
                        "Branch not found"
                ));

        assertThrows(
                ApiException.class,
                () -> service.branchPdf(branchId)
        );

        verify(branchService).requireAccessible(branchId);
        verifyNoInteractions(restaurants, tables, qr);
    }

    @Test
    void branchPdfContainsOnlyActiveTablesInExpectedOrder() {
        authenticate(Role.OWNER, restaurantA);

        Branch branch = mock(Branch.class);
        Restaurant restaurant = mock(Restaurant.class);

        DiningTable table2 = mock(DiningTable.class);
        DiningTable table10 = mock(DiningTable.class);
        DiningTable inactiveTable = mock(DiningTable.class);

        byte[] expectedPdf = new byte[]{4, 5, 6};

        when(branchService.requireAccessible(branchId))
                .thenReturn(branch);

        when(branch.getId()).thenReturn(branchId);
        when(branch.getRestaurantId()).thenReturn(restaurantA);
        when(branch.getName()).thenReturn("Gulshan");

        when(restaurants.findById(restaurantA))
                .thenReturn(Optional.of(restaurant));

        when(restaurant.getName()).thenReturn("SpiceRoute");

        when(table2.isActive()).thenReturn(true);
        when(table2.getLabel()).thenReturn("Table 2");

        when(table10.isActive()).thenReturn(true);
        when(table10.getLabel()).thenReturn("Table 10");

        when(inactiveTable.isActive()).thenReturn(false);

        when(tables.findByBranchIdAndRestaurantId(branchId, restaurantA))
                .thenReturn(List.of(
                        inactiveTable,
                        table10,
                        table2
                ));

        when(qr.branchPdf(
                "SpiceRoute",
                "Gulshan",
                List.of(table2, table10)
        )).thenReturn(expectedPdf);

        QrDownloadService.Download result = service.branchPdf(branchId);

        assertEquals("qr-gulshan.pdf", result.filename());
        assertArrayEquals(expectedPdf, result.bytes());

        verify(branchService).requireAccessible(branchId);
        verify(tables).findByBranchIdAndRestaurantId(branchId, restaurantA);

        verify(qr).branchPdf(
                "SpiceRoute",
                "Gulshan",
                List.of(table2, table10)
        );

        verify(qr, never()).branchPdf(
                any(),
                any(),
                argThat(list -> list.contains(inactiveTable))
        );
    }
}
