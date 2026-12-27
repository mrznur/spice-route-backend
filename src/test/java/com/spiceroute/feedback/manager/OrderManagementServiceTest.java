package com.spiceroute.feedback.manager;

import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.dining.*;
import com.spiceroute.feedback.domain.*;
import com.spiceroute.feedback.table.DiningTableRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class OrderManagementServiceTest {
    private final BranchService branches = mock(BranchService.class);
    private final DiningOrderRepository orders = mock(DiningOrderRepository.class);
    private final DiningOrderItemRepository items = mock(DiningOrderItemRepository.class);
    private final DiningBillRepository bills = mock(DiningBillRepository.class);
    private final DiningTableRepository tables = mock(DiningTableRepository.class);
    private final DiningSessionRepository sessions = mock(DiningSessionRepository.class);
    private final OrderPaymentRepository payments = mock(OrderPaymentRepository.class);

    private final UUID restaurantId = UUID.randomUUID();
    private final UUID branchId = UUID.randomUUID();
    private final UUID sessionId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();
    private final UUID tableId = UUID.randomUUID();
    private OrderManagementService service;
    private DiningOrder order;
    private DiningBill bill;
    private DiningSession session;

    @BeforeEach
    void setUp() {
        service = new OrderManagementService(branches, orders, items, bills, tables, sessions, payments);
        Branch branch = mock(Branch.class);
        when(branch.getRestaurantId()).thenReturn(restaurantId);
        when(branches.requireAccessible(branchId)).thenReturn(branch);

        order = new DiningOrder();
        order.setId(orderId);
        order.setRestaurantId(restaurantId);
        order.setBranchId(branchId);
        order.setDiningSessionId(sessionId);
        order.setTableId(tableId);
        order.setOrderNumber("SR-ORDER1");
        order.setStatus(OrderStatus.RECEIVED);
        order.setSubtotalBdt(new BigDecimal("640.00"));
        order.setTotalBdt(new BigDecimal("640.00"));
        when(orders.findByIdAndBranchId(orderId, branchId)).thenReturn(Optional.of(order));

        bill = new DiningBill();
        bill.setId(UUID.randomUUID());
        bill.setDiningSessionId(sessionId);
        bill.setBillNumber("BILL-TEST");
        bill.setSubtotalBdt(new BigDecimal("1000.00"));
        bill.setTotalBdt(new BigDecimal("1000.00"));
        bill.setStatus(BillStatus.UNPAID);
        when(bills.findByDiningSessionId(sessionId)).thenReturn(Optional.of(bill));
        when(payments.findFirstByBillIdAndStatusOrderByCreatedAtDesc(any(), any()))
                .thenReturn(Optional.empty());

        session = mock(DiningSession.class);
        when(session.getStatus()).thenReturn(DiningSessionStatus.OPEN);
        when(sessions.findOpenByIdAndRestaurantIdAndBranchIdForUpdate(sessionId, restaurantId, branchId))
                .thenReturn(Optional.of(session));
        when(items.findByOrderId(orderId)).thenReturn(List.of());
        when(tables.findByIdAndRestaurantId(tableId, restaurantId)).thenReturn(Optional.empty());
        when(sessions.findById(sessionId)).thenReturn(Optional.of(session));
    }

    @Test
    void cancellationLocksOpenSessionAndRecalculatesCombinedBill() {
        ManagedOrderResponse response = service.updateStatus(branchId, orderId, OrderStatus.CANCELLED);

        assertEquals("CANCELLED", response.status());
        assertEquals(new BigDecimal("360.00"), bill.getSubtotalBdt());
        assertEquals(new BigDecimal("360.00"), bill.getTotalBdt());
        verify(sessions).findOpenByIdAndRestaurantIdAndBranchIdForUpdate(sessionId, restaurantId, branchId);
        verify(bills).save(bill);
        verify(orders).save(order);
    }

    @Test
    void cancellationIsRejectedWhenSessionIsClosed() {
        when(sessions.findOpenByIdAndRestaurantIdAndBranchIdForUpdate(sessionId, restaurantId, branchId))
                .thenReturn(Optional.empty());

        ApiException exception = assertThrows(ApiException.class,
                () -> service.updateStatus(branchId, orderId, OrderStatus.CANCELLED));

        assertEquals(409, exception.getStatus().value());
        assertEquals(OrderStatus.RECEIVED, order.getStatus());
        verify(bills, never()).save(any());
        verify(orders, never()).save(any());
    }

    @Test
    void cancellationIsRejectedWhenPaymentHasStarted() {
        when(payments.findFirstByBillIdAndStatusOrderByCreatedAtDesc(
                bill.getId(), OrderPaymentStatus.PENDING)).thenReturn(Optional.of(mock(OrderPayment.class)));

        ApiException exception = assertThrows(ApiException.class,
                () -> service.updateStatus(branchId, orderId, OrderStatus.CANCELLED));

        assertEquals(409, exception.getStatus().value());
        assertEquals(new BigDecimal("1000.00"), bill.getTotalBdt());
        assertEquals(OrderStatus.RECEIVED, order.getStatus());
        verify(bills, never()).save(any());
        verify(orders, never()).save(any());
    }
}
