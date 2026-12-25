package com.spiceroute.feedback.table;

import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Branch;
import com.spiceroute.feedback.domain.DiningTable;
import com.spiceroute.feedback.domain.DiningSession;
import com.spiceroute.feedback.domain.DiningSessionStatus;
import com.spiceroute.feedback.domain.DiningOrder;
import com.spiceroute.feedback.dining.DiningSessionRepository;
import com.spiceroute.feedback.dining.DiningOrderRepository;
import com.spiceroute.feedback.domain.Role;
import com.spiceroute.feedback.table.DiningTableRepository;
import com.spiceroute.feedback.security.AuthPrincipal;
import com.spiceroute.feedback.subscription.SubscriptionLimitService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.StreamSupport;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TableServiceTest {

    @Mock
    private DiningTableRepository tables;

    @Mock
    private BranchService branchService;

    @Mock
    private SubscriptionLimitService subscriptionLimits;

    @Mock
    private DiningSessionRepository sessions;

    @Mock
    private DiningOrderRepository orders;

    @InjectMocks
    private TableService service;

    private UUID restaurantId;
    private UUID branchId;
    private UUID userId;
    private UUID tableId;

    @BeforeEach
    void setUp() {
        restaurantId = UUID.randomUUID();
        branchId = UUID.randomUUID();
        userId = UUID.randomUUID();
        tableId = UUID.randomUUID();

        authenticateOwner();

        when(branchService.requireAccessible(branchId))
                .thenReturn(branch());
    }

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private void authenticateOwner() {
        AuthPrincipal principal = new AuthPrincipal(
                userId,
                "owner@example.com",
                Role.OWNER,
                restaurantId
        );

        UsernamePasswordAuthenticationToken authentication =
                new UsernamePasswordAuthenticationToken(
                        principal, null, List.of());

        SecurityContextHolder.getContext()
                .setAuthentication(authentication);
    }

    private Branch branch() {
        Branch branch = new Branch();
        ReflectionTestUtils.setField(branch, "id", branchId);
        branch.setRestaurantId(restaurantId);
        branch.setName("Test Branch");
        branch.setAddress("Dhaka");
        return branch;
    }

    private DiningTable diningTable(String label, boolean active) {
        DiningTable table = new DiningTable();
        table.setRestaurantId(restaurantId);
        table.setBranchId(branchId);
        table.setLabel(label);
        table.setQrToken("test-token-" + label.replace(" ", "-"));
        table.setActive(active);
        return table;
    }

    @Test
    void listIncludesOpenSessionAndCurrentOrderState() {
        DiningTable table = diningTable("Table 1", true);
        ReflectionTestUtils.setField(table, "id", tableId);
        DiningSession session = mock(DiningSession.class);
        DiningOrder order = mock(DiningOrder.class);
        UUID sessionId = UUID.randomUUID();
        java.time.Instant openedAt = java.time.Instant.now();

        when(tables.findByBranchIdAndRestaurantId(branchId, restaurantId)).thenReturn(List.of(table));
        when(sessions.findByBranchIdAndStatus(branchId, DiningSessionStatus.OPEN)).thenReturn(List.of(session));
        when(session.getId()).thenReturn(sessionId);
        when(session.getTableId()).thenReturn(tableId);
        when(session.getOpenedAt()).thenReturn(openedAt);
        when(orders.findByDiningSessionIdIn(List.of(sessionId))).thenReturn(List.of(order));
        when(order.getDiningSessionId()).thenReturn(sessionId);
        when(order.getStatus()).thenReturn(com.spiceroute.feedback.domain.OrderStatus.PREPARING);
        when(order.getOrderNumber()).thenReturn("SR-1001");

        TableResponse response = service.list(branchId).get(0);

        assertEquals(sessionId, response.activeSessionId());
        assertEquals(openedAt, response.sessionOpenedAt());
        assertEquals("PREPARING", response.orderStatus());
        assertEquals("SR-1001", response.orderNumber());
    }

    @Test
    void singleTableCreationChecksQuotaBeforeSaving() {
        when(tables.save(any(DiningTable.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        TableResponse response = service.create(
                branchId, new TableRequest(" Table 1 ", null));

        assertEquals("Table 1", response.label());
        verify(subscriptionLimits)
                .requireCanAddTables(restaurantId, 1);
        verify(tables).save(argThat(table ->
                restaurantId.equals(table.getRestaurantId())
                        && branchId.equals(table.getBranchId())
                        && "Table 1".equals(table.getLabel())
        ));
    }

    @Test
    void rejectedSingleTableCreationDoesNotSaveTable() {
        doThrow(new ApiException(
                HttpStatus.CONFLICT, "Table limit reached"))
                .when(subscriptionLimits)
                .requireCanAddTables(restaurantId, 1);

        assertThrows(ApiException.class, () -> service.create(
                branchId, new TableRequest("Table 1", null)));

        verify(subscriptionLimits)
                .requireCanAddTables(restaurantId, 1);
        verify(tables, never()).save(any(DiningTable.class));
    }

    @Test
    void bulkCreationChecksQuotaOnlyForNewTables() {
        DiningTable existing = diningTable("Table 1", true);

        when(tables.findByBranchIdAndRestaurantId(branchId, restaurantId))
                .thenReturn(List.of(existing));

        when(tables.saveAll(anyList()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        BulkTablesResponse response = service.createBulk(
                branchId, new BulkTablesRequest(3, "Table"));

        assertEquals(2, response.created().size());
        assertEquals(
                List.of("Table 1"),
                response.skipped());

        verify(subscriptionLimits)
                .requireCanAddTables(restaurantId, 2);

        verify(tables).saveAll(argThat(saved -> {
            List<DiningTable> savedTables = StreamSupport
                    .stream(saved.spliterator(), false)
                    .toList();

            return savedTables.size() == 2
                    && savedTables.stream().anyMatch(
                            table -> "Table 2".equals(table.getLabel()))
                    && savedTables.stream().anyMatch(
                            table -> "Table 3".equals(table.getLabel()));
        }));
    }

    @Test
    void rejectedBulkCreationDoesNotSaveAnyTables() {
        doThrow(new ApiException(
                HttpStatus.CONFLICT, "Table limit reached"))
                .when(subscriptionLimits)
                .requireCanAddTables(restaurantId, 3);

        when(tables.findByBranchIdAndRestaurantId(branchId, restaurantId))
                .thenReturn(List.of());

        assertThrows(ApiException.class, () -> service.createBulk(
                branchId, new BulkTablesRequest(3, "Table")));

        verify(subscriptionLimits)
                .requireCanAddTables(restaurantId, 3);
        verify(tables, never()).saveAll(anyList());
    }

    @Test
    void rejectedTableReactivationKeepsTableInactive() {
        DiningTable inactiveTable = diningTable("Table 1", false);

        when(tables.findByIdAndRestaurantId(tableId, restaurantId))
                .thenReturn(Optional.of(inactiveTable));

        doThrow(new ApiException(
                HttpStatus.CONFLICT, "Table limit reached"))
                .when(subscriptionLimits)
                .requireCanAddTables(restaurantId, 1);

        assertThrows(ApiException.class, () -> service.update(
                tableId, new TableRequest("Table 1", true)));

        assertFalse(inactiveTable.isActive());

        verify(subscriptionLimits)
                .requireCanAddTables(restaurantId, 1);
    }
}
