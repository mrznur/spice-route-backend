package com.spiceroute.feedback.manager;

import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.dining.DiningOrderItemRepository;
import com.spiceroute.feedback.dining.DiningOrderRepository;
import com.spiceroute.feedback.domain.*;
import com.spiceroute.feedback.table.DiningTableRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.List;
import java.util.UUID;

@Service
public class ServiceOrderService {
    private final BranchService branches;
    private final DiningOrderRepository orders;
    private final DiningOrderItemRepository items;
    private final DiningTableRepository tables;

    public ServiceOrderService(BranchService branches, DiningOrderRepository orders,
            DiningOrderItemRepository items, DiningTableRepository tables) {
        this.branches = branches;
        this.orders = orders;
        this.items = items;
        this.tables = tables;
    }

    @Transactional(readOnly = true)
    public List<KitchenTicketResponse> kitchenQueue(UUID branchId) {
        branches.requireAccessible(branchId);
        return orders.findByBranchIdOrderByCreatedAtDesc(branchId).stream()
                .filter(o -> o.getStatus() == OrderStatus.RECEIVED
                        || o.getStatus() == OrderStatus.PREPARING)
                .map(this::kitchenResponse).toList();
    }

    @Transactional
    public KitchenTicketResponse updateKitchenStatus(UUID branchId, UUID orderId, OrderStatus next) {
        branches.requireAccessible(branchId);
        DiningOrder order = findOrderForUpdate(branchId, orderId);
        if (order.getStatus() != OrderStatus.RECEIVED || next != OrderStatus.PREPARING) {
            throw new ApiException(HttpStatus.CONFLICT, "Kitchen staff can only start a new order.");
        }
        if (order.isPreparationTimerEnabled()) {
            order.setPreparationStartedAt(java.time.Instant.now());
        }
        order.setStatus(OrderStatus.PREPARING);
        orders.save(order);
        List<DiningOrderItem> rows = items.findByOrderId(orderId);
        rows.forEach(item -> item.setPreparationStatus("PREPARING"));
        items.saveAll(rows);
        return kitchenResponse(order);
    }

    @Transactional
    public KitchenTicketResponse markItemReady(UUID branchId, UUID orderId, UUID itemId) {
        branches.requireAccessible(branchId);
        // Serialize item-ready transitions on the parent order row. Without this lock,
        // two final-item updates can each observe the other item as PREPARING and
        // leave every item READY while the order itself remains PREPARING.
        DiningOrder order = findOrderForUpdate(branchId, orderId);
        if (order.getStatus() != OrderStatus.PREPARING) {
            throw new ApiException(HttpStatus.CONFLICT, "Only items in a preparing order can be marked ready.");
        }
        List<DiningOrderItem> rows = items.findByOrderId(orderId);
        DiningOrderItem target = rows.stream().filter(item -> item.getId().equals(itemId))
                .findFirst().orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order item not found."));
        if (!"PREPARING".equals(target.getPreparationStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, "This item is already ready or not yet being prepared.");
        }
        target.setPreparationStatus("READY");
        items.save(target);
        if (!rows.isEmpty() && rows.stream().allMatch(item -> "READY".equals(item.getPreparationStatus()))) {
            order.setStatus(OrderStatus.READY);
            orders.save(order);
        }
        return kitchenResponse(order);
    }

    @Transactional(readOnly = true)
    public List<WaiterOrderResponse> waiterQueue(UUID branchId) {
        branches.requireAccessible(branchId);
        return orders.findByBranchIdOrderByCreatedAtDesc(branchId).stream()
                .filter(o -> o.getStatus() == OrderStatus.RECEIVED || o.getStatus() == OrderStatus.PREPARING || o.getStatus() == OrderStatus.READY)
                .map(this::waiterResponse).toList();
    }

    @Transactional
    public WaiterOrderResponse markServed(UUID branchId, UUID orderId, OrderStatus next) {
        branches.requireAccessible(branchId);
        DiningOrder order = findOrderForUpdate(branchId, orderId);
        if (order.getStatus() != OrderStatus.READY || next != OrderStatus.COMPLETED) {
            throw new ApiException(HttpStatus.CONFLICT, "Waiters can only mark ready orders as served.");
        }
        order.setStatus(OrderStatus.COMPLETED);
        orders.save(order);
        return waiterResponse(order);
    }

    private DiningOrder findOrderForUpdate(UUID branchId, UUID orderId) {
        return orders.findByIdAndBranchIdForUpdate(orderId, branchId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Order not found."));
    }

    private String tableLabel(DiningOrder order) {
        return tables.findByIdAndRestaurantId(order.getTableId(), order.getRestaurantId())
                .map(DiningTable::getLabel).orElse("Table");
    }

    private KitchenTicketResponse kitchenResponse(DiningOrder order) {
        List<KitchenTicketResponse.Item> rows = items.findByOrderId(order.getId()).stream()
                .map(i -> new KitchenTicketResponse.Item(i.getId(), i.getItemName(), i.getQuantity(), i.getSpecialInstructions(), i.getPreparationStatus()))
                .toList();
        return new KitchenTicketResponse(order.getId(), order.getOrderNumber(), tableLabel(order),
                order.getStatus().name(), order.getCreatedAt(), rows);
    }

    private WaiterOrderResponse waiterResponse(DiningOrder order) {
        List<WaiterOrderResponse.Item> rows = items.findByOrderId(order.getId()).stream()
                .map(i -> new WaiterOrderResponse.Item(i.getItemName(), i.getQuantity())).toList();
        return new WaiterOrderResponse(order.getId(), order.getOrderNumber(), tableLabel(order),
                order.getStatus().name(), order.getCreatedAt(), rows);
    }
}
