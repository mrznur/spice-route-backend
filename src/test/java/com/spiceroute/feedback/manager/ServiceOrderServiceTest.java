package com.spiceroute.feedback.manager;

import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.dining.DiningOrderItemRepository;
import com.spiceroute.feedback.dining.DiningOrderRepository;
import com.spiceroute.feedback.domain.*;
import com.spiceroute.feedback.table.DiningTableRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.*;

class ServiceOrderServiceTest {
    private final BranchService branches = mock(BranchService.class);
    private final DiningOrderRepository orders = mock(DiningOrderRepository.class);
    private final DiningOrderItemRepository items = mock(DiningOrderItemRepository.class);
    private final DiningTableRepository tables = mock(DiningTableRepository.class);
    private final UUID branchId = UUID.randomUUID();
    private final UUID restaurantId = UUID.randomUUID();
    private final UUID orderId = UUID.randomUUID();
    private final UUID tableId = UUID.randomUUID();
    private DiningOrder order;
    private ServiceOrderService service;

    @BeforeEach
    void setUp() {
        service = new ServiceOrderService(branches, orders, items, tables);
        Branch branch = mock(Branch.class);
        when(branch.getRestaurantId()).thenReturn(restaurantId);
        when(branches.requireAccessible(branchId)).thenReturn(branch);
        order = new DiningOrder();
        order.setId(orderId);
        order.setBranchId(branchId);
        order.setRestaurantId(restaurantId);
        order.setTableId(tableId);
        order.setOrderNumber("SR-TEST-1");
        order.setStatus(OrderStatus.PREPARING);
        when(orders.findByIdAndBranchIdForUpdate(orderId, branchId)).thenReturn(Optional.of(order));
        when(tables.findByIdAndRestaurantId(tableId, restaurantId)).thenReturn(Optional.empty());
    }

    @Test
    void marksOrderReadyWhenTheLastPreparingItemBecomesReady() {
        DiningOrderItem first = item("READY");
        DiningOrderItem last = item("PREPARING");
        when(items.findByOrderId(orderId)).thenReturn(List.of(first, last));

        KitchenTicketResponse response = service.markItemReady(branchId, orderId, last.getId());

        assertEquals("READY", response.status());
        assertEquals("READY", first.getPreparationStatus());
        assertEquals("READY", last.getPreparationStatus());
        verify(orders).findByIdAndBranchIdForUpdate(orderId, branchId);
        verify(orders).save(order);
    }

    @Test
    void keepsOrderPreparingWhileAnyItemIsStillPreparing() {
        DiningOrderItem first = item("PREPARING");
        DiningOrderItem second = item("PREPARING");
        when(items.findByOrderId(orderId)).thenReturn(List.of(first, second));

        KitchenTicketResponse response = service.markItemReady(branchId, orderId, first.getId());

        assertEquals("PREPARING", response.status());
        assertEquals("READY", first.getPreparationStatus());
        assertEquals("PREPARING", second.getPreparationStatus());
        verify(orders).findByIdAndBranchIdForUpdate(orderId, branchId);
        verify(orders, never()).save(order);
    }

    private DiningOrderItem item(String status) {
        DiningOrderItem item = new DiningOrderItem();
        item.setId(UUID.randomUUID());
        item.setOrderId(orderId);
        item.setItemName("Test item");
        item.setQuantity(1);
        item.setPreparationStatus(status);
        return item;
    }
}
