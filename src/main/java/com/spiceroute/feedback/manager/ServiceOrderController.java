package com.spiceroute.feedback.manager;

import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.UUID;

@Tag(name = "Service orders", description = "Role-specific kitchen and waiter queues")
@RestController
@RequestMapping("/api/branches/{branchId}")
public class ServiceOrderController {
    private final ServiceOrderService service;
    public ServiceOrderController(ServiceOrderService service) { this.service = service; }

    @GetMapping("/kitchen-orders")
    @PreAuthorize("hasAnyRole('OWNER','MANAGER','KITCHEN_STAFF')")
    public List<KitchenTicketResponse> kitchen(@PathVariable UUID branchId) {
        return service.kitchenQueue(branchId);
    }

    @PatchMapping("/kitchen-orders/{orderId}/status")
    @PreAuthorize("hasRole('KITCHEN_STAFF')")
    public KitchenTicketResponse kitchenStatus(@PathVariable UUID branchId,
            @PathVariable UUID orderId, @RequestBody OrderStatusRequest request) {
        return service.updateKitchenStatus(branchId, orderId, request.status());
    }

    @PatchMapping("/kitchen-orders/{orderId}/items/{itemId}/ready")
    @PreAuthorize("hasRole('KITCHEN_STAFF')")
    public KitchenTicketResponse itemReady(@PathVariable UUID branchId,
            @PathVariable UUID orderId, @PathVariable UUID itemId) {
        return service.markItemReady(branchId, orderId, itemId);
    }

    @GetMapping("/waiter-orders")
    @PreAuthorize("hasAnyRole('OWNER','MANAGER','WAITER')")
    public List<WaiterOrderResponse> waiter(@PathVariable UUID branchId) {
        return service.waiterQueue(branchId);
    }

    @PatchMapping("/waiter-orders/{orderId}/status")
    @PreAuthorize("hasRole('WAITER')")
    public WaiterOrderResponse waiterStatus(@PathVariable UUID branchId,
            @PathVariable UUID orderId, @RequestBody OrderStatusRequest request) {
        return service.markServed(branchId, orderId, request.status());
    }
}
